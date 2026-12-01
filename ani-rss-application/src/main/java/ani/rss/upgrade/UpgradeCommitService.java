package ani.rss.upgrade;

import ani.rss.commons.GsonStatic;
import ani.rss.download.DownloaderClient;
import ani.rss.entity.torrent.TorrentsInfo;
import ani.rss.persistence.DatabaseManager;
import ani.rss.upgrade.UpgradeModels.*;
import ani.rss.util.other.ConfigUtil;
import ani.rss.util.other.TorrentUtil;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.concurrent.locks.ReentrantLock;

@Service
public class UpgradeCommitService {
    private static final ReentrantLock COMMIT=UpgradeFileCoordinator.LOCK;
    private static final Map<String,ReentrantLock> TARGET_LOCKS=new java.util.concurrent.ConcurrentHashMap<>();
    private final UpgradeRepository repository;
    private final LibraryPathMappingService paths;
    private final SpaceReservationService space;
    private final MediaInventoryService inventory;
    @jakarta.annotation.Resource private UpgradeDownloadService downloads;
    private final ChapterCommitLockService chapterLocks=new ChapterCommitLockService();
    public UpgradeCommitService(UpgradeRepository repository,LibraryPathMappingService paths,SpaceReservationService space,MediaInventoryService inventory) {
        this.repository=repository; this.paths=paths; this.space=space; this.inventory=inventory;
    }
    static ReentrantLock targetLock(String targetId) {
        return TARGET_LOCKS.computeIfAbsent(targetId,id->new ReentrantLock());
    }

    public static boolean committing() { return COMMIT.isLocked(); }
    public void saveJob(Job job) {
        if(repository.cancelRequested(job.getId())&&!Set.of(JobState.INSTALLING,JobState.INSTALLED,JobState.CLEANING_OLD,JobState.CLEANUP_PENDING,JobState.COMPLETED).contains(job.getState())) {
            job.setState(JobState.CANCELLED); job.setMessage("已取消，保留已下载文件");
        }
        repository.save("upgrade_jobs",job.getId(),job.getTargetId(),job.getIdentityKey(),job.getState().name(),1,job);
    }
    private void saveFile(JobFile file) { repository.save("upgrade_job_files",file.getId(),file.getJobId(),null,file.getState(),1,file); }

    public void prepare(Job job,Target target,List<JobFile> incoming,List<Version> oldVersions) throws IOException {
        if(repository.cancelRequested(job.getId())) throw new IOException("CANCEL_REQUESTED");
        if(job.getState()!=JobState.VERIFYING) throw new IllegalStateException("提交清单只能由已校验任务建立");
        List<Version> expanded=new ArrayList<>(oldVersions);
        Set<String> replacingVideos=oldVersions.stream().map(Version::getId).collect(java.util.stream.Collectors.toSet());
        for(Version subtitle:repository.all("upgrade_versions",target.getId(),"ACTIVE",Version.class)) {
            if(!"SUBTITLE".equals(subtitle.getKind())||subtitle.isProtectedVersion()||subtitle.getPath()==null) continue;
            boolean exclusive=!subtitle.getRelatedVersionIds().isEmpty()&&replacingVideos.containsAll(subtitle.getRelatedVersionIds());
            if(subtitle.getRelatedVersionIds().isEmpty()) exclusive=oldVersions.stream().anyMatch(video->subtitle.getPath().startsWith(video.getPath().replaceFirst("\\.[^.]+$","")+"."));
            if(exclusive) expanded.add(subtitle);
        }
        oldVersions=expanded;
        for(Version old:oldVersions) {
            inventory.validateAdopted(old);
            if(repository.all("upgrade_versions",null,"ACTIVE",Version.class).stream().anyMatch(v->Objects.equals(v.getPath(),old.getPath())&&(v.isProtectedVersion()||!Objects.equals(v.getTargetId(),target.getId())))) throw new IOException("OLD_PATH_SHARED_OR_PROTECTED");
            Set<String> coverage=new TreeSet<>();
            for(JobFile file:incoming) {
                Release next=file.getAttributes(),previous=old.getAttributes();
                if(UpgradeScheduler.sameChapter(next,previous)) coverage.addAll(next.getEpisodes());
            }
            if(old.isProtectedVersion()||!coverage.containsAll(old.getAttributes().getEpisodes())) throw new IOException("OLD_COVERAGE_NOT_REPLACED");
        }
        String root=target.getOutputRoot();
        if(root==null||root.isBlank()) throw new IOException("OUTPUT_ROOT_REQUIRED");
        Path outputRoot=Path.of(root).toAbsolutePath().normalize();
        if(target.getOutputDirectory()!=null) outputRoot=allowedRoot(Path.of(target.getOutputDirectory()),ConfigUtil.snapshot().getUpgrade());
        if(!Files.isDirectory(outputRoot)) throw new IOException("OUTPUT_ROOT_NOT_ACCESSIBLE");
        repository.resetPlannedFiles(job.getId()); job.getVersionIds().clear();
        for(JobFile file:incoming) {
            file.setId(UUID.randomUUID().toString()); file.setJobId(job.getId()); file.setAction("INSTALL"); file.setAllowedRoot(outputRoot.toString());
            Path destination=Path.of(file.getDestination()).toAbsolutePath().normalize();
            paths.requireSafe(destination,outputRoot,false);
            if(Files.exists(destination)) throw new IOException("DESTINATION_ALREADY_EXISTS");
            file.setDestination(destination.toString()); file.setTemporary(destination.resolveSibling(destination.getFileName()+".install-"+job.getId()).toString());
            file.setVersionId(UUID.randomUUID().toString()); saveFile(file);
        }
        for(Version old:oldVersions) {
            if(old.getPath()==null) throw new IOException("OLD_PATH_UNAVAILABLE");
            Path oldPath=Path.of(old.getPath());
            Path allowed=allowedRoot(oldPath,ConfigUtil.snapshot().getUpgrade());
            paths.requireSafe(oldPath,allowed,true);
            var attributes=Files.readAttributes(oldPath,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
            if(old.getSize()!=attributes.size()||old.getModifiedAt()!=attributes.lastModifiedTime().toMillis()) throw new IOException("OLD_FILE_CHANGED");
            JobFile deletion=new JobFile(); deletion.setId(UUID.randomUUID().toString()); deletion.setJobId(job.getId()); deletion.setAction("DELETE_OLD");
            deletion.setSource(oldPath.toString()); deletion.setAllowedRoot(allowed.toString()); deletion.setVersionId(old.getId());
            deletion.setSize(attributes.size()); deletion.setModifiedAt(attributes.lastModifiedTime().toMillis()); deletion.setFileKey(Objects.toString(attributes.fileKey(),null));
            deletion.setSha256(MediaVerificationService.sha256(oldPath)); deletion.setAttributes(old.getAttributes()); saveFile(deletion);
            job.getVersionIds().add(old.getId());
            if("AUTOMATIC_UPGRADE".equals(old.getOrigin())&&old.getSourcePath()!=null&&!old.getSourcePath().equals(old.getPath())) {
                Set<String> replacing=oldVersions.stream().map(Version::getId).collect(java.util.stream.Collectors.toSet());
                boolean referenced=repository.all("upgrade_versions",null,"ACTIVE",Version.class).stream().anyMatch(v->!replacing.contains(v.getId())&&(Objects.equals(v.getSourcePath(),old.getSourcePath())||Objects.equals(v.getPath(),old.getSourcePath())));
                Path sourcePath=Path.of(old.getSourcePath()); String staging=ConfigUtil.snapshot().getUpgrade().getStagingRoot();
                if(!referenced&&staging!=null&&!staging.isBlank()&&Files.isRegularFile(sourcePath,LinkOption.NOFOLLOW_LINKS)&&sourcePath.toAbsolutePath().normalize().startsWith(Path.of(staging).toAbsolutePath().normalize())) {
                    paths.requireSafe(sourcePath,Path.of(staging),true); var a=Files.readAttributes(sourcePath,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
                    JobFile sourceDelete=new JobFile(); sourceDelete.setId(UUID.randomUUID().toString()); sourceDelete.setJobId(job.getId()); sourceDelete.setAction("DELETE_SOURCE"); sourceDelete.setSource(sourcePath.toString()); sourceDelete.setAllowedRoot(staging); sourceDelete.setVersionId(old.getId()); sourceDelete.setSize(a.size()); sourceDelete.setModifiedAt(a.lastModifiedTime().toMillis()); sourceDelete.setFileKey(Objects.toString(a.fileKey(),null)); sourceDelete.setSha256(MediaVerificationService.sha256(sourcePath)); sourceDelete.setAttributes(old.getAttributes()); saveFile(sourceDelete);
                } else repository.event(job.getId(),"SOURCE_RETAINED","旧媒体链接将删除，共享下载源或未授权源路径保留");
            }
        }
        job.setBaselineFingerprint(baseline(target,incoming));
        job.setState(JobState.READY_TO_COMMIT); saveJob(job);
    }
    /** Only media identity and decision fields participate; scan timestamps and evidence do not. */
    private String baseline(Target target,List<JobFile> incoming) {
        List<Map<String,Object>> snapshot=new ArrayList<>();
        for(Version version:repository.all("upgrade_versions",target.getId(),"ACTIVE",Version.class)) {
            Release old=version.getAttributes();
            if(old==null||!"VIDEO".equals(version.getKind())||incoming.stream().map(JobFile::getAttributes).filter(Objects::nonNull).noneMatch(next->
                    UpgradeScheduler.sameChapter(next,old)
                    &&!Collections.disjoint(next.getEpisodes(),old.getEpisodes()))) continue;
            Map<String,Object> row=new LinkedHashMap<>();
            row.put("id",version.getId()); row.put("path",version.getPath()); row.put("size",version.getSize()); row.put("mtime",version.getModifiedAt()); row.put("fileKey",version.getFileKey()); row.put("sha256",version.getSha256());
            row.putAll(comparisonFields(old));
            snapshot.add(row);
        }
        snapshot.sort(Comparator.comparing(row->Objects.toString(row.get("id"),"")));
        return cn.hutool.crypto.SecureUtil.sha256(GsonStatic.toJson(snapshot));
    }
    private static Map<String,Object> comparisonFields(Release release) {
        Map<String,Object> row=new LinkedHashMap<>();
        row.put("subject",release.getSubjectId()); row.put("season",release.getSeason()); row.put("chapters",new TreeSet<>(release.getEpisodes())); row.put("kind",release.getChapterType()); row.put("edition",release.getContentEdition());
        row.put("resolution",release.getResolution()); row.put("groups",new TreeSet<>(release.getGroups())); row.put("languages",new TreeSet<>(release.getLanguages())); row.put("layout",release.getSubtitleLayout()); row.put("packaging",release.getSubtitlePackaging()); row.put("source",release.getSourceType()); row.put("codec",release.getCodec()); row.put("container",release.getContainer()); row.put("correction",release.getCorrection());
        return row;
    }
    public String comparisonFingerprint(Target target,QualityPolicyEngine.Policy policy,Release release) {
        return comparisonFingerprint(target,policy,release,false);
    }
    String comparisonFingerprint(Target target,QualityPolicyEngine.Policy policy,Release release,boolean archive) {
        JobFile view=new JobFile(); view.setAttributes(release);
        List<Map<String,Object>> protection=repository.all("upgrade_versions",target.getId(),"ACTIVE",Version.class).stream()
                .filter(v->"VIDEO".equals(v.getKind())&&v.getAttributes()!=null&&UpgradeScheduler.sameChapter(v.getAttributes(),release)&&!Collections.disjoint(v.getAttributes().getEpisodes(),release.getEpisodes()))
                .sorted(Comparator.comparing(Version::getId)).map(v->Map.<String,Object>of("id",v.getId(),"protected",v.isProtectedVersion())).toList();
        String comparison=GsonStatic.toJson(Map.of("baseline",baseline(target,List.of(view)),"candidate",comparisonFields(release),
                "policyId",Objects.toString(policy.getId(),""),"policyRevision",policy.getRevision(),"targetRevision",target.getRevision(),"releaseRevision",release.getRevision(),"protection",protection));
        return cn.hutool.crypto.SecureUtil.sha256(archive?"ARCHIVE_ONCE:"+comparison:comparison);
    }
    public static Path allowedRoot(Path path,UpgradeSettings settings) throws IOException {
        List<Path> roots=new ArrayList<>();
        for(var mapping:settings.getEmbyMappings()) roots.add(Path.of(mapping.localRoot()).toAbsolutePath().normalize());
        for(String root:Arrays.asList(settings.getTvRoot(),settings.getMovieRoot())) if(root!=null&&!root.isBlank()) roots.add(Path.of(root).toAbsolutePath().normalize());
        return roots.stream().filter(path.toAbsolutePath().normalize()::startsWith).max(Comparator.comparingInt(Path::getNameCount)).orElseThrow(()->new IOException("OLD_FILE_OUTSIDE_LIBRARY_ROOTS"));
    }

    public void commit(Job job,Target target) throws IOException {
        ReentrantLock targetLock=targetLock(target.getId());
        targetLock.lock();
        try {
            Job saved=repository.get("upgrade_jobs",job.getId(),Job.class).orElseThrow();
            if(saved.getState()==JobState.COMPLETED) return;
            if (!job.getState().commitStarted() && repository.commitPendingForTarget(target.getId(),job.getId())) throw new IOException("PREVIOUS_COMMIT_RECOVERY_PENDING");
            List<JobFile> files=repository.all("upgrade_job_files",job.getId(),null,JobFile.class);
            List<JobFile> installs=files.stream().filter(f->"INSTALL".equals(f.getAction())).toList();
            if(installs.isEmpty()) throw new IOException("INSTALL_MANIFEST_EMPTY");
            boolean installed=Set.of(JobState.INSTALLED,JobState.CLEANING_OLD,JobState.CLEANUP_PENDING).contains(job.getState());
            if(!installed) {
                try(var lease=UpgradeFileCoordinator.lease()) {
                    boolean recovering=job.getState()==JobState.INSTALLING;
                    var config=ConfigUtil.snapshot();
                    if(!recovering&&(repository.cancelRequested(job.getId())||config.getUpgradeMode()!=UpgradeMode.AUTOMATIC||!Objects.equals(config.getUpgradeModeRevision(),job.getGeneration()))) throw new IOException("MODE_OR_CONFIGURATION_CHANGED");
                    if(!recovering) {
                        var policy=repository.get("upgrade_policies",job.getPolicyId(),QualityPolicyEngine.Policy.class).orElseThrow();
                        Target latest=repository.get("upgrade_targets",target.getId(),Target.class).orElseThrow();
                        Release release=repository.get("upgrade_releases",job.getReleaseId(),Release.class).orElse(null);
                        if(job.getReleaseId()!=null&&release==null) throw new IOException("RELEASE_IDENTITY_MISSING");
                        if(release!=null) {
                            if(SourceIdentityRules.unverifiedRss(latest,release,release.getTitle())) throw new IOException("RSS_SUBJECT_IDENTITY_UNVERIFIED");
                            for(JobFile file:installs) if("VIDEO".equals(file.getKind())
                                    &&SourceIdentityRules.unverifiedRss(latest,release,UpgradePaths.fileName(Path.of(file.getSource()))))
                                throw new IOException("RSS_FILE_IDENTITY_UNVERIFIED");
                        }
                        var manual=UpgradeFileCoordinator.findActiveManualSubscription(latest.getSubjectId());
                        if(manual.isPresent()) {
                            latest.setYieldedSubscriptionId(manual.get().getId());
                            repository.save("upgrade_targets",latest.getId(),latest.getLibraryId(),latest.getSubjectId()+":"+latest.getLibraryId(),latest.getState(),latest.getRevision(),latest);
                            UpgradeFileCoordinator.pauseForManual(job,this);
                            return;
                        }
                        if(job.getTargetRevision()>0) {
                            var selections=new UpgradeCampaignService(repository,new QualityPolicyEngine());
                            Campaign selected=selections.selectCampaign(latest);
                            if(!config.getUpgrade().hasLibrary(latest.getLibraryId())||selected==null||!Objects.equals(selections.effectivePolicy(latest,selected).getId(),job.getPolicyId()))
                                throw new IOException("POLICY_OR_TARGET_CHANGED");
                            if("ARCHIVE_ONCE".equals(selected.effectiveActionMode())) {
                                List<Version> active=repository.all("upgrade_versions",latest.getId(),"ACTIVE",Version.class).stream()
                                        .filter(version->version.isActive()&&"VIDEO".equals(version.getKind())&&version.getAttributes()!=null).toList();
                                if(installs.stream().filter(file->"VIDEO".equals(file.getKind())).map(JobFile::getAttributes).anyMatch(attributes->
                                        attributes.getEpisodes().stream().anyMatch(episode->UpgradeCoverageService.covered(active,attributes.getChapterType(),episode))))
                                    throw new IOException("ARCHIVE_ALREADY_COLLECTED");
                            }
                        }
                        if(policy.getRevision()!=job.getPolicyRevision()||latest.isExcluded()||job.getTargetRevision()>0&&latest.getRevision()!=job.getTargetRevision()) throw new IOException("POLICY_OR_TARGET_CHANGED");
                        if(!Objects.equals(job.getBaselineFingerprint(),baseline(latest,installs))) {
                            job.setState(JobState.VERIFYING); job.setReasonCode("BASELINE_CHANGED"); job.setMessage("已有版本发生变化，重新校验已下载资源与当前基线"); job.setRetryAt(0); job.setRetryable(true); saveJob(job);
                            chapterLocks.release(job.getId()); throw new IOException("BASELINE_CHANGED");
                        }
                    }
                    if(!chapterLocks.acquire(job,target,installs,System.currentTimeMillis())) throw new IOException("CHAPTER_COMMIT_BUSY");
                    job.setState(JobState.INSTALLING); saveJob(job);
                }
                for(JobFile file:installs) install(file);
                List<Version> versions=installedVersions(job,target,installs);
                try(var lease=UpgradeFileCoordinator.lease()) {
                    DatabaseManager.transaction(c->{ publishInstalled(job,target,versions); return null; });
                }
                repository.event(job.getId(),"INSTALLED","已验证新版安装完成，开始精确清理旧版");
            } else if(!chapterLocks.acquire(job,target,installs,System.currentTimeMillis())) throw new IOException("CHAPTER_COMMIT_BUSY");
            cleanup(job);
        } finally {
            try { space.release("install:"+job.getId()); }
            finally { targetLock.unlock(); }
        }
    }

    private List<Version> installedVersions(Job job,Target target,List<JobFile> installs) throws IOException {
        List<Version> installedVersions=new ArrayList<>();
        for(JobFile file:installs) {
            Version version=new Version(); version.setId(file.getVersionId()); version.setTargetId(target.getId()); version.setLibraryId(target.getLibraryId());
            version.setPath(file.getDestination()); version.setOrigin("AUTOMATIC_UPGRADE"); version.setAttributes(file.getAttributes());
            version.setKind(file.getKind()); version.setSourcePath(file.getSource());
            repository.get("upgrade_releases",job.getReleaseId(),Release.class).ifPresent(r->version.setDownloadHash(r.getInfoHash())); version.setDownloaderType(job.getDownloaderType());
            try {
                var actual=Files.readAttributes(Path.of(file.getDestination()),BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
                version.setModifiedAt(actual.lastModifiedTime().toMillis()); version.setFileKey(Objects.toString(actual.fileKey(),null));
            } catch(IOException e) { throw new IOException("安装文件无法读取",e); }
            version.setSize(file.getSize()); version.setSha256(file.getSha256()); version.setAccessible(true);
            installedVersions.add(version);
        }
        for(Version subtitle:installedVersions) if("SUBTITLE".equals(subtitle.getKind())) for(Version video:installedVersions) {
            if("VIDEO".equals(video.getKind())&&subtitle.getPath().startsWith(video.getPath().replaceFirst("\\.[^.]+$","")+".")) subtitle.getRelatedVersionIds().add(video.getId());
        }
        return installedVersions;
    }

    private void publishInstalled(Job job,Target target,List<Version> versions) {
        for(Version version:versions) {
            repository.save("upgrade_versions",version.getId(),target.getId(),null,"ACTIVE",1,version);
        }
        backfillSeason(target,versions);
        job.setState(JobState.INSTALLED);
        saveJob(job);
    }

    private void backfillSeason(Target target,List<Version> versions) {
        Target latest=repository.get("upgrade_targets",target.getId(),Target.class).orElse(target);
        if(latest.getSeason()!=null||SubjectEpisodeResolver.isMovie(latest)) return;
        Set<Integer> seasons=new HashSet<>();
        for(Version version:versions) if("VIDEO".equals(version.getKind())) seasons.add(version.getAttributes().getSeason());
        if(seasons.size()!=1||seasons.contains(null)) return;
        Integer season=seasons.iterator().next();
        latest.setSeason(season);
        repository.save("upgrade_targets",latest.getId(),latest.getLibraryId(),latest.getSubjectId()+":"+latest.getLibraryId(),latest.getState(),latest.getRevision(),latest);
        target.setSeason(season);
    }

    public Job resolveCleanup(String id,String action) throws IOException {
        if(!"RETRY".equals(action)&&!"KEEP_OLD".equals(action)) throw new IllegalArgumentException("清理操作仅支持 RETRY 或 KEEP_OLD");
        Job initial=repository.get("upgrade_jobs",id,Job.class).orElseThrow();
        ReentrantLock targetLock=targetLock(initial.getTargetId());
        targetLock.lock();
        try {
            Job job=repository.get("upgrade_jobs",id,Job.class).orElseThrow();
            List<JobFile> files=repository.all("upgrade_job_files",id,null,JobFile.class);
            List<JobFile> installs=files.stream().filter(file->"INSTALL".equals(file.getAction())).toList();
            boolean installing=job.getState()==JobState.INSTALLING&&!installs.isEmpty()
                    &&installs.stream().allMatch(file->"INSTALLED".equals(file.getState()));
            if(job.getState()!=JobState.CLEANUP_PENDING&&!installing) throw new IllegalArgumentException("仅新版安装完成且待清理的任务可人工收口");
            if("RETRY".equals(action)) {
                job.setRetryAt(0);
                saveJob(job);
                return job;
            }
            Target target=installing?repository.get("upgrade_targets",job.getTargetId(),Target.class).orElseThrow():null;
            List<Version> recovered;
            if(target!=null) {
                verifyInstalled(installs);
                recovered=installedVersions(job,target,installs);
            } else recovered=List.of();
            try(var lease=UpgradeFileCoordinator.lease()) {
                DatabaseManager.transaction(c->{
                    if(target!=null) publishInstalled(job,target,recovered);
                    for(JobFile file:files) {
                        if(!Set.of("DELETE_OLD","DELETE_SOURCE").contains(file.getAction())||"DELETED".equals(file.getState())) continue;
                        file.setState("RETAINED_MANUAL");
                        file.setError(null);
                        saveFile(file);
                        retire(file,"SUPERSEDED_RETAINED");
                    }
                    job.setReservedBytes(0);
                    finish(job,"UPGRADE_COMPLETE_OLD_RETAINED","新版已安装，已按人工确认保留旧文件并完成收口");
                    repository.scheduleTarget(job.getTargetId(),0);
                    return null;
                });
            }
            space.release("download:"+job.getId());
            return job;
        } finally { targetLock.unlock(); }
    }

    private void install(JobFile file) throws IOException {
        Path source=Path.of(file.getSource()), destination=Path.of(file.getDestination()), temporary=Path.of(file.getTemporary()), root=Path.of(file.getAllowedRoot());
        paths.requireSafe(destination,root,false); paths.requireSafe(temporary,root,false);
        Path sourceRoot=UpgradePaths.parent(source.toAbsolutePath()); paths.requireSafe(source,sourceRoot,true);
        if(Files.exists(destination)) {
            if(!MediaVerificationService.sha256(destination).equals(file.getSha256())) throw new IOException("DESTINATION_CONFLICT");
            try(var lease=UpgradeFileCoordinator.lease()) {
                file.setState("INSTALLED"); file.setError(null); saveFile(file);
            }
            return;
        }
        if(!MediaVerificationService.sha256(source).equals(file.getSha256())) throw new IOException("VERIFIED_SOURCE_CHANGED");
        Files.createDirectories(UpgradePaths.parent(destination)); paths.requireSafe(destination,root,false);
        if(Files.exists(temporary)&&"COPY_INCOMPLETE".equals(file.getState())) {
            paths.requireSafe(temporary,root,true);
            if(!UpgradePaths.fileName(temporary).equals(destination.getFileName()+".install-"+file.getJobId())) throw new IOException("INSTALL_TEMPORARY_IDENTITY_CONFLICT");
            // Recover one explicitly journalled partial copy; no directory cleanup.
            try(var lease=UpgradeFileCoordinator.lease()) {
                Files.delete(temporary); file.setState("PLANNED"); file.setError(null); saveFile(file);
            }
        }
        if(!Files.exists(temporary)) {
            try { space.reserve("install:"+file.getJobId(),UpgradePaths.parent(destination),0,ConfigUtil.snapshot().getUpgrade().getReserveBytes()); Files.createLink(temporary,source); }
            catch(IOException|UnsupportedOperationException e) {
                space.reserve("install:"+file.getJobId(),UpgradePaths.parent(destination),file.getSize(),ConfigUtil.snapshot().getUpgrade().getReserveBytes());
                // CREATE_NEW proves ownership before journalling the exact temporary file.
                // A write failure or process restart can then recover on the first retry.
                try(var output=Files.newOutputStream(temporary,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)) {
                    try(var lease=UpgradeFileCoordinator.lease()) {
                        file.setState("COPY_INCOMPLETE"); file.setError("INSTALL_COPY_INCOMPLETE"); saveFile(file);
                    }
                    try(var input=Files.newInputStream(source)) { input.transferTo(output); }
                } catch(IOException copyError) {
                    if("COPY_INCOMPLETE".equals(file.getState())) throw new IOException("INSTALL_COPY_INCOMPLETE",copyError);
                    throw copyError;
                }
            }
        }
        var verifiedTemporary=Files.readAttributes(temporary,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
        if(verifiedTemporary.size()!=file.getSize()||!MediaVerificationService.sha256(temporary).equals(file.getSha256())) {
            if(!"COPY_INCOMPLETE".equals(file.getState())) throw new IOException("INSTALL_TEMPORARY_IDENTITY_CONFLICT");
            throw new IOException("INSTALL_COPY_INCOMPLETE");
        }
        try(var lease=UpgradeFileCoordinator.lease()) {
            paths.requireSafe(destination,root,false);
            paths.requireSafe(temporary,root,true);
            var current=Files.readAttributes(temporary,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
            if(current.size()!=verifiedTemporary.size()||!current.lastModifiedTime().equals(verifiedTemporary.lastModifiedTime())
                    ||!Objects.equals(current.fileKey(),verifiedTemporary.fileKey())) throw new IOException("INSTALL_TEMPORARY_IDENTITY_CONFLICT");
            // Same-directory rename with no replacement of an existing destination.
            Files.move(temporary,destination);
            if(!Files.isReadable(destination)) throw new IOException("INSTALLED_FILE_NOT_READABLE");
            file.setState("INSTALLED"); file.setError(null); saveFile(file);
        }
    }

    private void verifyInstalled(List<JobFile> installs) throws IOException {
        for(JobFile file:installs) {
            Path destination=Path.of(file.getDestination());
            paths.requireSafe(destination,Path.of(file.getAllowedRoot()),true);
            if(!MediaVerificationService.sha256(destination).equals(file.getSha256())) throw new IOException("INSTALLED_VERSION_CHANGED");
        }
    }

    private void cleanup(Job job) throws IOException {
        List<JobFile> files=repository.all("upgrade_job_files",job.getId(),null,JobFile.class);
        List<JobFile> installs=files.stream().filter(file->"INSTALL".equals(file.getAction())).toList();
        try {
            verifyInstalled(installs);
            try(var lease=UpgradeFileCoordinator.lease()) {
                job.setState(JobState.CLEANING_OLD); saveJob(job);
            }
            for(JobFile file:files) {
                if(!Set.of("DELETE_OLD","DELETE_SOURCE").contains(file.getAction())
                        ||Set.of("DELETED","RETAINED_MANUAL").contains(file.getState())) continue;
                if("RETAINED_SHARED_SOURCE".equals(file.getState())) {
                    // Older manifests could record retention before retiring the version.
                    if("DELETE_OLD".equals(file.getAction())) {
                        try(var lease=UpgradeFileCoordinator.lease()) {
                            repository.get("upgrade_versions",file.getVersionId(),Version.class).filter(Version::isActive)
                                    .ifPresent(version->retire(version,"SUPERSEDED_SEEDING"));
                        }
                    }
                    continue;
                }
                checkOldReferences(job,file);
                if("DELETE_SOURCE".equals(file.getAction())&&sourceReferenced(job,file)) {
                    retain(file,false);
                    continue;
                }
                Path old=Path.of(file.getSource());
                boolean exists=Files.exists(old,LinkOption.NOFOLLOW_LINKS);
                if(exists) {
                    checkOldFile(file,old,"OLD_FILE_CHANGED",true);
                    if(!mayRemoveFile(job,file)) {
                        retain(file,"DELETE_OLD".equals(file.getAction()));
                        continue;
                    }
                    checkOldFile(file,old,"OLD_FILE_CHANGED_AFTER_STOP",true);
                }
                try(var lease=UpgradeFileCoordinator.lease()) {
                    checkOldReferences(job,file);
                    if("DELETE_SOURCE".equals(file.getAction())&&sourceReferenced(job,file)) {
                        retain(file,false);
                        continue;
                    }
                    if(exists) {
                        checkOldFile(file,old,"OLD_FILE_CHANGED_AFTER_STOP",false);
                        Files.delete(old);
                    } else if(Files.exists(old,LinkOption.NOFOLLOW_LINKS)) throw new IOException("OLD_FILE_CHANGED");
                    DatabaseManager.transaction(c->{
                        file.setState("DELETED"); file.setError(null); saveFile(file);
                        if("DELETE_OLD".equals(file.getAction())) retire(file,"RETIRED");
                        return null;
                    });
                }
            }
            cleanCopiedStaging(job,installs);
            boolean retained=files.stream().anyMatch(file->"DELETE_OLD".equals(file.getAction())&&"RETAINED_SHARED_SOURCE".equals(file.getState()));
            try(var lease=UpgradeFileCoordinator.lease()) {
                DatabaseManager.transaction(c->{
                    finish(job,"UPGRADE_COMPLETE",retained?"新版已安装，部分旧文件因仍在做种已暂留并退役版本记录":"新版已安装，旧文件已按归属完成清理");
                    return null;
                });
            }
        } catch(IOException|RuntimeException e) {
            try(var lease=UpgradeFileCoordinator.lease()) {
                job.setState(JobState.CLEANUP_PENDING); job.setReasonCode("OLD_CLEANUP_FAILED"); job.setMessage("新版可用，旧文件清理待重试："+Objects.toString(e.getMessage(),"IO_ERROR")); job.setRetryable(true); saveJob(job);
            }
            throw e;
        }
    }

    private void cleanCopiedStaging(Job job,List<JobFile> installs) throws IOException {
        UpgradeDownloadService transfers=downloads==null
                ?new UpgradeDownloadService(repository,paths,new MediaVerificationService(),new ReleaseAnalysisService(),space)
                :downloads;
        transfers.cleanOwnedStaging(job,installs);
    }

    private void checkOldReferences(Job job,JobFile file) throws IOException {
        if("DELETE_OLD".equals(file.getAction())&&repository.all("upgrade_versions",null,"ACTIVE",Version.class).stream()
                .anyMatch(v->Objects.equals(v.getPath(),file.getSource())&&(v.isProtectedVersion()||!Objects.equals(v.getTargetId(),job.getTargetId()))))
            throw new IOException("OLD_PATH_SHARED_OR_PROTECTED");
    }

    private boolean sourceReferenced(Job job,JobFile file) {
        return repository.all("upgrade_versions",null,"ACTIVE",Version.class).stream().anyMatch(v->!job.getVersionIds().contains(v.getId())
                &&(Objects.equals(v.getSourcePath(),file.getSource())||Objects.equals(v.getPath(),file.getSource())));
    }

    private void checkOldFile(JobFile file,Path old,String error,boolean hash) throws IOException {
        paths.requireSafe(old,Path.of(file.getAllowedRoot()),true);
        var attributes=Files.readAttributes(old,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
        if(attributes.size()!=file.getSize()||attributes.lastModifiedTime().toMillis()!=file.getModifiedAt()
                ||!Objects.equals(Objects.toString(attributes.fileKey(),null),file.getFileKey())
                ||hash&&!MediaVerificationService.sha256(old).equals(file.getSha256())) throw new IOException(error);
    }

    private void retain(JobFile file,boolean retire) {
        try(var lease=UpgradeFileCoordinator.lease()) {
            DatabaseManager.transaction(c->{
                file.setState("RETAINED_SHARED_SOURCE"); saveFile(file);
                if(retire) retire(file,"SUPERSEDED_SEEDING");
                return null;
            });
        }
    }

    static boolean retainedVersion(Version version) {
        return "SUPERSEDED_SEEDING".equals(version.getState())||"SUPERSEDED_RETAINED".equals(version.getState());
    }

    static String indexedVersionState(Version version) {
        return version.isActive()?"ACTIVE":retainedVersion(version)?version.getState():"RETIRED";
    }

    private void retire(JobFile file,String state) {
        repository.get("upgrade_versions",file.getVersionId(),Version.class).ifPresent(version->retire(version,state));
    }

    private void retire(Version version,String state) {
        version.setActive(false); version.setState(state);
        repository.save("upgrade_versions",version.getId(),version.getTargetId(),null,state,1,version);
    }

    private void finish(Job job,String reason,String message) {
        job.setState(JobState.COMPLETED); job.setReasonCode(reason); job.setMessage(message);
        job.setRetryAt(0); job.setRetryable(false); saveJob(job);
        chapterLocks.release(job.getId());
        repository.event(job.getId(),reason,message);
    }

    private boolean mayRemoveFile(Job replacement,JobFile file) throws IOException {
        boolean source="DELETE_SOURCE".equals(file.getAction());
        Version version=repository.get("upgrade_versions",file.getVersionId(),Version.class).orElse(null);
        if(version==null) return false;
        var config=ConfigUtil.snapshot();
        var ownership=new UpgradeOwnershipService();
        var transfer=ownership.installedTransfer(version).orElse(null);
        boolean separateLink=!source&&!Objects.equals(version.getSourcePath(),file.getSource());
        boolean exclusive=transfer!=null&&Objects.equals(transfer.job().getDownloaderIdentity(),UpgradeDownloadService.downloaderIdentity(config))
                &&repository.transferConsumer(transfer.job()).isEmpty()
                &&repository.all("upgrade_versions",null,"ACTIVE",Version.class).stream().noneMatch(other->
                        !replacement.getVersionIds().contains(other.getId())&&version.getDownloadHash().equalsIgnoreCase(other.getDownloadHash()));
        if(source) {
            String root=config.getUpgrade().getStagingRoot();
            if(!exclusive||root==null||root.isBlank()||!Path.of(file.getSource()).toAbsolutePath().normalize()
                    .startsWith(Path.of(root).toAbsolutePath().normalize().resolve(".ani-rss-upgrade").resolve(transfer.job().getId()))) return false;
        } else if(!exclusive&&!separateLink) return false;
        if(!exclusive&&(config.getDownloadToolHost()==null||config.getDownloadToolHost().isBlank())) return separateLink;

        DownloaderClient client=TorrentUtil.client();
        if(client==null) throw new IOException("DOWNLOADER_UNAVAILABLE_FOR_CLEANUP");
        var inventory=client.inventory();
        if(!inventory.isSuccess()) throw new IOException("DOWNLOADER_SNAPSHOT_FAILED");
        TorrentsInfo ownedTask=null;
        for(TorrentsInfo task:inventory.value()) {
            boolean sameHash=version.getDownloadHash()!=null&&version.getDownloadHash().equalsIgnoreCase(task.getHash());
            if(exclusive&&sameHash&&!transfer.stopped()&&transfer.remoteId()!=null
                    &&(transfer.remoteId().equals(task.getId())||transfer.remoteId().equalsIgnoreCase(task.getHash()))
                    &&UpgradeOwnershipService.sameSaveRoot(task,transfer.saveRoot())) ownedTask=task;
            else if(source&&sameHash||taskUsesPath(task,file,config)) return false;
        }
        if(ownedTask!=null&&!client.delete(ownedTask,false).isSuccess()) throw new IOException("OLD_TASK_STOP_FAILED");
        if(exclusive&&!transfer.stopped()) ownership.stopped(transfer.job());
        return true;
    }
    private boolean taskUsesPath(TorrentsInfo task,JobFile file,ani.rss.entity.Config config) {
        if(task.getFilesSupplier()==null||task.getSavePath()==null) return false;
        for(String name:task.getFilesSupplier().get()) {
            String remote=Path.of(name).isAbsolute()||name.startsWith("/")?name:task.getSavePath()+"/"+name;
            try { if(paths.map(remote,config.getUpgrade().getDownloaderMappings()).equals(Path.of(file.getSource()))) return true; }
            catch(IllegalArgumentException ignored) { }
        }
        return false;
    }
}
