package ani.rss.upgrade;

import ani.rss.upgrade.UpgradeModels.*;
import ani.rss.util.other.ConfigUtil;
import cn.hutool.crypto.SecureUtil;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Stream;

@Service
public class LocalLibraryIndexService implements MediaInventoryService {
    private static final String LOCAL = UpgradeSettings.LOCAL_LIBRARY_ID;
    private static final Set<String> VIDEOS = Set.of("mkv","mp4","avi","webm","ts");
    private static final Set<String> SUBTITLES = Set.of("ass","ssa","srt","vtt");
    private static final Pattern SEASON = Pattern.compile("(?i)Season[ ._-]*(\\d{1,3})");

    private final UpgradeRepository repository;
    private final LibraryPathMappingService paths;
    private final ReleaseAnalysisService analysis;

    public LocalLibraryIndexService(UpgradeRepository repository, LibraryPathMappingService paths, ReleaseAnalysisService analysis) {
        this.repository = repository;
        this.paths = paths;
        this.analysis = analysis;
    }

    @Override public boolean isFresh(String libraryId) {
        return LOCAL.equals(libraryId) && roots(ConfigUtil.snapshot().getUpgrade()).anyMatch(Files::isDirectory);
    }

    @Override public boolean scanStep(String libraryId) {
        if (!LOCAL.equals(libraryId)) throw new IllegalArgumentException("本地媒体库 ID 无效");
        var configured = roots(ConfigUtil.snapshot().getUpgrade()).toList();
        if (configured.isEmpty() || configured.stream().anyMatch(root -> !Files.isDirectory(root) || !Files.isReadable(root)))
            throw new IllegalArgumentException("LOCAL_LIBRARY_ROOT_UNAVAILABLE");
        Cursor cursor = new Cursor();
        cursor.setId("local:" + LOCAL);
        cursor.setScope(LOCAL);
        cursor.setComplete(true);
        cursor.setLastSuccess(System.currentTimeMillis());
        repository.save("upgrade_scan_cursors",cursor.getId(),LOCAL,null,"COMPLETE",1,cursor);
        return true;
    }

    static String outputRoot(Target target, UpgradeSettings settings) {
        String primary = SubjectEpisodeResolver.isMovie(target) ? settings.getMovieRoot() : settings.getTvRoot();
        return UpgradeSettings.blank(primary)
                ? (SubjectEpisodeResolver.isMovie(target) ? settings.getTvRoot() : settings.getMovieRoot()) : primary;
    }

    @Override public List<Version> adopt(Target target) throws IOException {
        var settings = ConfigUtil.snapshot().getUpgrade();
        List<Version> existing = repository.all("upgrade_versions",target.getId(),null,Version.class);
        Map<Path,Version> installed = new HashMap<>();
        for (Version version : existing)
            if ("AUTOMATIC_UPGRADE".equals(version.getOrigin()) && version.getPath()!=null)
                installed.put(path(version.getPath()),version);
        List<Version> adopted = new ArrayList<>();
        Set<Path> validDirectories = new LinkedHashSet<>();
        for (Path directory : directories(target,settings)) {
            Path root = allowedRoot(directory,settings);
            paths.requireSafe(directory,root,false);
            List<Path> files;
            try (var walk = Files.walk(directory,3)) {
                files = walk.filter(file -> Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))
                        .filter(file -> !temporary(directory.relativize(file)))
                        .filter(file -> VIDEOS.contains(extension(file)) || SUBTITLES.contains(extension(file))).toList();
            } catch (UncheckedIOException error) {
                throw error.getCause();
            }
            Map<Path,List<Path>> subtitles = new HashMap<>();
            for (Path file : files) {
                paths.requireSafe(file,root,true);
                if (SUBTITLES.contains(extension(file)))
                    subtitles.computeIfAbsent(file.getParent(),parent -> new ArrayList<>()).add(file);
            }
            for (Path video : files) {
                if (!VIDEOS.contains(extension(video))) continue;
                Version automatic = installed.get(video);
                if (automatic != null) {
                    if (automatic.getAttributes()!=null && automatic.getAttributes().getSeason()==null && target.getSeason()!=null) {
                        automatic.getAttributes().setSeason(target.getSeason());
                        save(automatic);
                    }
                    if (automatic.isActive()) {
                        validDirectories.add(directory);
                        adopted.add(automatic);
                    }
                    continue;
                }
                Release attributes = localAttributes(target,video,root,directory);
                if (attributes == null) continue;
                String stem = stem(video);
                List<Path> related = subtitles.getOrDefault(video.getParent(),List.of()).stream()
                        .filter(file -> stem(file).equals(stem) || stem(file).startsWith(stem + ".")).toList();
                for (Path subtitle : related) attributes.getLanguages().addAll(analysis.parse(UpgradePaths.fileName(subtitle),target.getSubjectId(),"LOCAL_SCAN").getLanguages());
                if (!related.isEmpty() && attributes.getSubtitlePackaging()==null) attributes.setSubtitlePackaging("EXTERNAL");
                Version version = adoptFile(target,video,"VIDEO",attributes);
                adopted.add(version);
                if (version.isActive()) validDirectories.add(directory);
                for (Path subtitle : related) adoptSubtitle(target,subtitle,attributes,version.getId());
            }
        }
        for (Version version : existing) {
            if (!version.isActive() || !"LOCAL_ADOPTED".equals(version.getOrigin()) || !Files.notExists(path(version.getPath()),LinkOption.NOFOLLOW_LINKS)) continue;
            version.setAccessible(false);
            version.setActive(false);
            save(version);
        }
        Set<Integer> seasons=new HashSet<>();
        for(Version version:adopted)
            if(version.isActive()&&version.getAttributes()!=null&&version.getAttributes().getSeason()!=null) seasons.add(version.getAttributes().getSeason());
        boolean seasonInferred=target.getSeason()==null&&seasons.size()==1;
        if(seasonInferred) {
            target.setSeason(seasons.iterator().next());
            for(Version version:adopted) if(version.getAttributes()!=null&&version.getAttributes().getSeason()==null) {
                version.getAttributes().setSeason(target.getSeason());
                save(version);
            }
        }
        boolean directoryInferred=validDirectories.size()==1 && target.getOutputDirectory()==null;
        if (directoryInferred) {
            Path directory = validDirectories.iterator().next();
            target.setOutputDirectory(directory.toString());
            target.setOutputRoot(allowedRoot(directory,settings).toString());
        }
        if(directoryInferred||seasonInferred) {
            target.setRevision(target.getRevision()+1);
            repository.save("upgrade_targets",target.getId(),LOCAL,target.getSubjectId()+":"+LOCAL,target.getState(),target.getRevision(),target);
        }
        return adopted;
    }

    private List<Path> directories(Target target, UpgradeSettings settings) throws IOException {
        if (!UpgradeSettings.blank(target.getOutputDirectory())) {
            Path chosen = path(target.getOutputDirectory());
            if (Files.exists(chosen,LinkOption.NOFOLLOW_LINKS)) {
                paths.requireSafe(chosen,allowedRoot(chosen,settings),false);
                if (!Files.isDirectory(chosen,LinkOption.NOFOLLOW_LINKS)) throw new IOException("LOCAL_OUTPUT_DIRECTORY_INVALID");
                return List.of(chosen);
            }
        }
        String configured = outputRoot(target,settings);
        if (UpgradeSettings.blank(configured)) return List.of();
        Path root = path(configured);
        if (!Files.isDirectory(root)) return List.of();
        List<Path> matches = new ArrayList<>();
        try (var children = Files.newDirectoryStream(root)) {
            for (Path child : children) {
                var attributes = Files.readAttributes(child,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
                if (!attributes.isDirectory() || attributes.isSymbolicLink() || attributes.isOther() || temporary(root.relativize(child))) continue;
                paths.requireSafe(child,root,false);
                String name = UpgradePaths.fileName(child);
                if (name.equals(UpgradeDownloadService.safeName(target.getTitle())) || SubjectEpisodeResolver.exactName(target,name)) {
                    matches.add(child);
                    continue;
                }
                try {
                    if (target.getSubjectId().equals(ExistingMetadataEvidence.readShow(child,root).bangumiId())) matches.add(child);
                } catch (IOException error) {
                    // Unrelated directories can only be selected by affirmative, readable NFO evidence.
                    repository.event(target.getId(),error.getMessage(),"无法用本地 NFO 确认目录："+child);
                }
            }
        }
        return matches;
    }

    private Release localAttributes(Target target, Path video, Path root, Path directory) throws IOException {
        ExistingMetadataEvidence.Context metadata;
        try {
            metadata = ExistingMetadataEvidence.read(video,root,true);
        } catch (IOException error) {
            if (!"EXISTING_NFO_PROVIDER_CONFLICT".equals(error.getMessage())) throw error;
            metadata = null;
        }
        if (metadata==null || metadata.bangumiId()!=null && !metadata.bangumiId().equals(target.getSubjectId())) {
            repository.event(target.getId(),"EXISTING_NFO_PROVIDER_CONFLICT","本地 NFO 作品 ID 冲突，跳过："+video);
            return null;
        }
        Release attributes = analysis.parse(UpgradePaths.fileName(video),target.getSubjectId(),"LOCAL_SCAN");
        Release supplement = analysis.parse(metadata.text(),target.getSubjectId(),"EXISTING_NFO");
        attributes.setAnalysisContext(metadata.text());
        if (attributes.getGroups().isEmpty()) attributes.getGroups().addAll(supplement.getGroups());
        if (attributes.getGroups().isEmpty()) attributes.getGroups().addAll(metadata.groups());
        attributes.getLanguages().addAll(supplement.getLanguages());
        attributes.setContainer(extension(video));
        if (attributes.getSeason()==null) {
            for (Path parent=video.getParent(); parent!=null && parent.startsWith(directory); parent=parent.getParent()) {
                var match=SEASON.matcher(UpgradePaths.fileName(parent));
                if (match.matches()) { attributes.setSeason(Integer.valueOf(match.group(1))); break; }
            }
            if (attributes.getSeason()==null) attributes.setSeason(target.getSeason());
        }
        SubjectEpisodeResolver.normalizeChapters(target,attributes);
        return attributes;
    }

    private Version adoptFile(Target target, Path file, String kind, Release attributes) throws IOException {
        String id = target.getId()+":local:"+SecureUtil.sha256(file.toString());
        Version version = repository.get("upgrade_versions",id,Version.class).orElseGet(Version::new);
        var stat = Files.readAttributes(file,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
        if (!stat.isRegularFile() || stat.isSymbolicLink()) throw new IOException("LOCAL_BASELINE_CHANGED");
        version.setId(id);
        version.setTargetId(target.getId());
        version.setLibraryId(LOCAL);
        version.setOrigin("LOCAL_ADOPTED");
        version.setPath(file.toString());
        version.setKind(kind);
        version.setAttributes(attributes);
        if (!version.isAccessible()&&!UpgradeCommitService.retainedVersion(version)) version.setActive(true);
        version.setAccessible(true);
        version.setSize(stat.size());
        version.setModifiedAt(stat.lastModifiedTime().toMillis());
        version.setFileKey(Objects.toString(stat.fileKey(),null));
        save(version);
        return version;
    }

    private void adoptSubtitle(Target target, Path subtitle, Release attributes, String videoId) throws IOException {
        Version version = adoptFile(target,subtitle,"SUBTITLE",attributes);
        if (version.getRelatedVersionIds().add(videoId)) save(version);
    }

    private void save(Version version) {
        if(!UpgradeCommitService.retainedVersion(version)) version.setState(version.isActive()?"ACTIVE":"RETIRED");
        repository.save("upgrade_versions",version.getId(),version.getTargetId(),null,version.getState(),1,version);
    }

    @Override public void validateAdopted(Version version) throws IOException {
        if (!"LOCAL_ADOPTED".equals(version.getOrigin())) return;
        if(UpgradeSettings.blank(version.getPath())) throw new IOException("LOCAL_BASELINE_CHANGED");
        try {
            Path file = path(version.getPath());
            paths.requireSafe(file,allowedRoot(file,ConfigUtil.snapshot().getUpgrade()),true);
            var stat = Files.readAttributes(file,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
            if (stat.isRegularFile() && version.getSize()==stat.size() && version.getModifiedAt()==stat.lastModifiedTime().toMillis()) return;
        } catch (IOException | IllegalArgumentException error) {
            throw new IOException("LOCAL_BASELINE_CHANGED",error);
        }
        throw new IOException("LOCAL_BASELINE_CHANGED");
    }

    public Map<String,Object> testLocal() {
        var settings = ConfigUtil.snapshot().getUpgrade();
        RootCheck tv = check(settings.getTvRoot()), movie = check(settings.getMovieRoot()), staging = check(settings.getStagingRoot());
        boolean disjoint = !staging.configured() || Stream.of(tv,movie).filter(RootCheck::configured)
                .allMatch(root -> !"LOCAL_PATH_INVALID".equals(root.error()) && !"LOCAL_PATH_INVALID".equals(staging.error())
                        && !overlaps(path(root.path()),path(staging.path())));
        boolean libraryReady = (tv.configured() || movie.configured()) && (!tv.configured() || tv.ready()) && (!movie.configured() || movie.ready());
        return Map.of("tvRoot",tv,"movieRoot",movie,"stagingRoot",staging,"stagingDisjoint",disjoint,
                "ready",libraryReady && staging.ready() && disjoint);
    }

    public record RootCheck(String path, boolean configured, boolean exists, boolean directory, boolean readable,
                            boolean writable, Long usableBytes, String error) {
        boolean ready() { return directory && readable && writable && error==null; }
    }

    private static RootCheck check(String value) {
        if (UpgradeSettings.blank(value)) return new RootCheck(value,false,false,false,false,false,null,null);
        try {
            Path root=path(value);
            boolean directory=Files.isDirectory(root);
            boolean readable=directory && Files.isReadable(root), writable=directory && Files.isWritable(root);
            try {
                return new RootCheck(value,true,Files.exists(root),directory,readable,writable,directory?Files.getFileStore(root).getUsableSpace():null,null);
            } catch (IOException error) {
                return new RootCheck(value,true,true,directory,readable,writable,null,"LOCAL_DISK_SPACE_UNAVAILABLE");
            }
        } catch (InvalidPathException error) {
            return new RootCheck(value,true,false,false,false,false,null,"LOCAL_PATH_INVALID");
        }
    }

    private static boolean overlaps(Path first, Path second) {
        if(first.startsWith(second)||second.startsWith(first)) return true;
        try {
            first=resolvedPath(first);
            second=resolvedPath(second);
            return first.startsWith(second)||second.startsWith(first);
        } catch(IOException error) {
            // A path whose real location cannot be inspected cannot establish disjoint storage.
            return true;
        }
    }

    private static Path resolvedPath(Path requested) throws IOException {
        for(Path ancestor=requested;ancestor!=null;ancestor=ancestor.getParent()) {
            if(Files.exists(ancestor,LinkOption.NOFOLLOW_LINKS))
                return ancestor.toRealPath().resolve(ancestor.relativize(requested));
        }
        return requested;
    }

    private static Stream<Path> roots(UpgradeSettings settings) {
        return Stream.of(settings.getTvRoot(),settings.getMovieRoot()).filter(root -> !UpgradeSettings.blank(root)).map(LocalLibraryIndexService::path).distinct();
    }

    static Path allowedRoot(Path file, UpgradeSettings settings) throws IOException {
        return roots(settings).filter(file::startsWith).max(Comparator.comparingInt(Path::getNameCount))
                .orElseThrow(() -> new IOException("LOCAL_FILE_OUTSIDE_LIBRARY_ROOTS"));
    }

    private static Path path(String value) { return Path.of(value).toAbsolutePath().normalize(); }
    private static String stem(Path file) { return UpgradePaths.fileName(file).replaceFirst("\\.[^.]+$",""); }
    private static String extension(Path file) {
        String name=UpgradePaths.fileName(file);
        int dot=name.lastIndexOf('.');
        return dot<0?"":name.substring(dot+1).toLowerCase(Locale.ROOT);
    }
    private static boolean temporary(Path relative) {
        for (Path part:relative) {
            String name=part.toString();
            if (name.contains(".install-") || name.contains(".metadata-")) return true;
        }
        return false;
    }
}
