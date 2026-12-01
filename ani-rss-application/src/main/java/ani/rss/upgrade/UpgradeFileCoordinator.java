package ani.rss.upgrade;

import ani.rss.entity.Ani;
import ani.rss.util.other.ConfigUtil;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.locks.ReentrantLock;

/** Single-instance file mutation barrier shared with the original lifecycle. */
public final class UpgradeFileCoordinator {
    public static final ReentrantLock LOCK=new ReentrantLock(true);
    private UpgradeFileCoordinator() {}
    public static Lease lease() { LOCK.lock(); return new Lease(); }
    public static boolean recoveryPending() {
        return new UpgradeRepository().commitPending(null);
    }
    public static final class Lease implements AutoCloseable {
        private Lease() {}
        @Override public void close() { LOCK.unlock(); }
    }
    private static final java.util.regex.Pattern SUBJECT=java.util.regex.Pattern.compile("/subject/(\\d+)(?:/|$|[?#])");

    public static Optional<Ani> findActiveManualSubscription(String subjectId) {
        return activeManualSubscriptions(subjectId).stream().findFirst();
    }

    static List<Ani> activeManualSubscriptions(String subjectId) {
        if(subjectId==null) return List.of();
        return ani.rss.util.other.AniUtil.ANI_LIST.stream()
                .filter(ani->Boolean.TRUE.equals(ani.getEnable())&&ani.getBgmUrl()!=null)
                .filter(ani->{ var match=SUBJECT.matcher(ani.getBgmUrl()); return match.find()&&subjectId.equals(match.group(1)); })
                .toList();
    }

    public static boolean managed(Ani subscription) {
        return persistentConflict(subscription,null);
    }
    static final String YIELDED="YIELDED_TO_MANUAL_SUBSCRIPTION";

    static void pauseForManual(UpgradeModels.Job job,UpgradeCommitService commits) {
        job.setState(UpgradeModels.JobState.PAUSED);
        job.setReasonCode(YIELDED);
        job.setMessage("首页手动订阅运行中，自动化已自动让权");
        job.setRetryAt(System.currentTimeMillis()+900_000L);
        commits.saveJob(job);
    }

    /** Recovery claims remain authoritative after mode changes and campaign pauses. */
    public static boolean persistentConflict(Ani subscription,UpgradeModels.Release release) {
        if(subscription==null||subscription.getBgmUrl()==null) return false;
        var match=java.util.regex.Pattern.compile("/subject/(\\d+)(?:/|$|[?#])").matcher(subscription.getBgmUrl());
        if(!match.find()) return false;
        var locks=new ChapterCommitLockService();
        Path save=null;
        for(var target:new UpgradeRepository().targetsForSubject(match.group(1))) {
            if(!match.group(1).equals(target.getSubjectId())||!locks.held(target.getSubjectId(),target.getLibraryId(),target,release)) continue;
            if(save==null) save=Path.of(new ani.rss.service.DownloadService().getDownloadPath(subscription,ConfigUtil.snapshot())).toAbsolutePath().normalize();
            if(matchesOutput(target,save)) return true;
        }
        return false;
    }
    private static boolean matchesOutput(UpgradeModels.Target target,Path save) {
        return java.util.stream.Stream.of(target.getOutputRoot(),target.getOutputDirectory()).filter(Objects::nonNull).filter(root->!root.isBlank())
                .anyMatch(root->save.startsWith(Path.of(root).toAbsolutePath().normalize()));
    }
    public static void migrated(Ani subscription,String oldRoot,String newRoot) {
        if(subscription.getBgmUrl()==null) return;
        var match=java.util.regex.Pattern.compile("/subject/(\\d+)").matcher(subscription.getBgmUrl()); if(!match.find()) return;
        UpgradeRepository repository=new UpgradeRepository(); Path previous=Path.of(oldRoot).toAbsolutePath().normalize(),next=Path.of(newRoot).toAbsolutePath().normalize();
        // Preserve the independent identity and exact known file manifest even
        // when automatic upgrade was not configured before completion.
        var ownership=new ani.rss.ownership.OwnershipRepository();
        Map<String,Object> archive=new LinkedHashMap<>(); archive.put("subjectId",match.group(1)); archive.put("subscriptionId",subscription.getId());
        archive.put("title",subscription.getTitle()); archive.put("originalTitle",subscription.getJpTitle()); archive.put("season",subscription.getSeason());
        archive.put("directory",next.toString()); archive.put("rss",subscription.getUrl()); archive.put("premiereVerified",false);
        archive.put("files",ownership.listBySubscription(subscription.getId()).stream().map(owner->Map.of("ownership",owner,"files",ownership.listFiles(owner.ownershipId()))).toList());
        String archiveId="completion-archive:"+subscription.getId(); repository.save("upgrade_events",archiveId,match.group(1),archiveId,"COMPLETION_ARCHIVE",1,archive);
        if(repository.targetsForSubject(match.group(1)).isEmpty()) {
            var saved=new UpgradeModels.Target(); saved.setId(UUID.randomUUID().toString()); saved.setSubjectId(match.group(1)); saved.setLibraryId("UNASSIGNED");
            saved.setTitle(subscription.getTitle()); saved.setOriginalTitle(subscription.getJpTitle()); saved.setFinished(true); saved.setState("WAITING_LIBRARY"); saved.setOutputDirectory(next.toString());
            saved.setPremiereSource("COMPLETION_ARCHIVE_UNVERIFIED");
            if(subscription.getUrl()!=null&&!subscription.getUrl().isBlank()) saved.getRssUrls().add(subscription.getUrl());
            repository.save("upgrade_targets",saved.getId(),saved.getLibraryId(),saved.getSubjectId()+":"+saved.getLibraryId(),saved.getState(),1,saved);
        }
        var settings=ConfigUtil.snapshot().getUpgrade();
        for(var target:repository.targetsForSubject(match.group(1))) {
            boolean moved=false;
            Path localRoot=null;
            if(UpgradeSettings.LOCAL_LIBRARY_ID.equals(target.getLibraryId())) {
                try {
                    Path root=LocalLibraryIndexService.allowedRoot(next,settings);
                    new LibraryPathMappingService().requireSafe(next,root,false);
                    if(java.nio.file.Files.isDirectory(next,java.nio.file.LinkOption.NOFOLLOW_LINKS)) localRoot=root;
                } catch(java.io.IOException ignored) { /* Keep the previous library location if completion moved outside configured roots. */ }
            }
            for(var version:repository.all("upgrade_versions",target.getId(),"ACTIVE",UpgradeModels.Version.class)) {
                // The local index assigns file identity from the path and reconciles moved files on the next scan.
                if("LOCAL_ADOPTED".equals(version.getOrigin())||version.getPath()==null||!Path.of(version.getPath()).toAbsolutePath().normalize().startsWith(previous)) continue;
                Path destination=next.resolve(previous.relativize(Path.of(version.getPath()).toAbsolutePath().normalize()));
                try {
                    if(!java.nio.file.Files.isRegularFile(destination,java.nio.file.LinkOption.NOFOLLOW_LINKS)) continue;
                    var attrs=java.nio.file.Files.readAttributes(destination,java.nio.file.attribute.BasicFileAttributes.class,java.nio.file.LinkOption.NOFOLLOW_LINKS);
                    version.setPath(destination.toString()); version.setSize(attrs.size()); version.setModifiedAt(attrs.lastModifiedTime().toMillis()); version.setFileKey(Objects.toString(attrs.fileKey(),null));
                    repository.save("upgrade_versions",version.getId(),target.getId(),null,"ACTIVE",1,version); moved=true;
                } catch(java.io.IOException e) { repository.event(target.getId(),"MIGRATION_PATH_RECHECK_REQUIRED","完结迁移后的版本路径需要重新核对"); }
            }
            if(moved||localRoot!=null||"UNASSIGNED".equals(target.getLibraryId())) {
                target.setOutputDirectory(next.toString());
                if(localRoot!=null) target.setOutputRoot(localRoot.toString());
                target.setFinished(true);
                target.setReachedTopQuality(false); target.setTopQualityPolicyFingerprint(null); target.setNextScan(0);
                target.setRevision(target.getRevision()+1);
                repository.save("upgrade_targets",target.getId(),target.getLibraryId(),target.getSubjectId()+":"+target.getLibraryId(),target.getState(),target.getRevision(),target);
                repository.event(target.getId(),"COMPLETION_TARGET_PRESERVED","完结迁移已同步版本位置，持续监控档案保留");
            }
        }
    }
}
