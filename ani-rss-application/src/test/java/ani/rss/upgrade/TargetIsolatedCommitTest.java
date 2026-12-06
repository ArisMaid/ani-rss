package ani.rss.upgrade;

import ani.rss.download.DownloaderClient;
import ani.rss.download.DownloaderResult;
import ani.rss.entity.Config;
import ani.rss.entity.torrent.TorrentsInfo;
import ani.rss.persistence.DatabaseManager;
import ani.rss.upgrade.UpgradeModels.*;
import ani.rss.util.other.ConfigUtil;
import ani.rss.util.other.TorrentUtil;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TargetIsolatedCommitTest {
    @TempDir Path temporary;
    private Config original;
    private String previousConfig;
    private Path library,staging;
    private UpgradeRepository repository;
    private UpgradeCommitService commits;
    private UpgradeDownloadService downloads;
    private SpaceReservationService space;
    private DownloaderClient client;

    @BeforeEach void configure() throws Exception {
        previousConfig=System.getProperty("CONFIG");
        original=ConfigUtil.snapshot();
        System.setProperty("CONFIG",temporary.resolve("config").toString());
        DatabaseManager.close();
        ConfigUtil.load();
        library=Files.createDirectory(temporary.resolve("library"));
        staging=Files.createDirectory(temporary.resolve("staging"));
        var settings=new UpgradeSettings();
        settings.setTvRoot(library.toString()); settings.setStagingRoot(staging.toString()); settings.setReserveBytes(0);
        settings.setDownloaderMappings(List.of(new UpgradeSettings.PathMapping("/staging",staging.toString())));
        var config=ConfigUtil.snapshot().setUpgrade(settings).setUpgradeMode(UpgradeMode.AUTOMATIC)
                .setDownloadToolType("qBittorrent").setDownloadToolHost("http://127.0.0.1:1");
        ConfigUtil.sync(config);
        repository=new UpgradeRepository();
        space=new SpaceReservationService();
        var paths=new LibraryPathMappingService();
        downloads=new UpgradeDownloadService(repository,paths,new MediaVerificationService(),new ReleaseAnalysisService(),space);
        commits=new UpgradeCommitService(repository,paths,space,mock(MediaInventoryService.class));
        ReflectionTestUtils.setField(commits,"downloads",downloads);
        client=mock(DownloaderClient.class);
        when(client.inventory()).thenReturn(DownloaderResult.success(List.of()));
        var policy=new QualityPolicyEngine.Policy(); policy.setId("policy");
        repository.save("upgrade_policies",policy.getId(),null,null,"ACTIVE",1,policy);
    }

    @AfterEach void restore() {
        DatabaseManager.close();
        if(previousConfig==null) System.clearProperty("CONFIG"); else System.setProperty("CONFIG",previousConfig);
        ConfigUtil.load();
        original.setUpgradeModeRevision(ConfigUtil.snapshot().getUpgradeModeRevision());
        ConfigUtil.sync(original);
        ani.rss.util.basic.LogUtil.loadLogback();
    }

    @Test void pendingCleanupBlocksOnlyItsOwnTargetAndCanBeManuallyResolved() throws Exception {
        Target a=target("a","100"), b=target("b","200");
        Version old=old(a);
        Job stuck=prepare("stuck",a,List.of(old));
        Job other=prepare("other",b,List.of());
        Job same=prepare("same",a,List.of());
        Files.writeString(Path.of(old.getPath()),"changed old file");
        assertEquals("OLD_FILE_CHANGED",assertThrows(IOException.class,()->commits.commit(stuck,a)).getMessage());
        assertEquals(JobState.CLEANUP_PENDING,stuck.getState());
        assertFalse(new ChapterCommitLockService().list(stuck.getId()).isEmpty());
        assertEquals("PREVIOUS_COMMIT_RECOVERY_PENDING",assertThrows(IOException.class,()->commits.commit(same,a)).getMessage());
        commits.commit(other,b);
        assertEquals(JobState.COMPLETED,other.getState());

        stuck.setRetryAt(Long.MAX_VALUE); commits.saveJob(stuck);
        assertEquals(0,commits.resolveCleanup(stuck.getId(),"RETRY").getRetryAt());
        assertEquals(JobState.CLEANUP_PENDING,storedJob(stuck).getState());
        Job resolved=commits.resolveCleanup(stuck.getId(),"KEEP_OLD");
        assertEquals(JobState.COMPLETED,resolved.getState());
        assertEquals("UPGRADE_COMPLETE_OLD_RETAINED",resolved.getReasonCode());
        assertEquals("changed old file",Files.readString(Path.of(old.getPath())));
        assertEquals("SUPERSEDED_RETAINED",storedVersion(old).getState()); assertFalse(storedVersion(old).isActive());
        assertTrue(repository.all("upgrade_job_files",stuck.getId(),"RETAINED_MANUAL",JobFile.class).stream()
                .anyMatch(file->"DELETE_OLD".equals(file.getAction())));
        assertTrue(new ChapterCommitLockService().list(stuck.getId()).isEmpty());
        assertThrows(IllegalArgumentException.class,()->commits.resolveCleanup(stuck.getId(),"RETRY"));
    }

    @Test void keepingOldAfterAllMovesRecoversTheMissingInstalledVersionRows() throws Exception {
        Target target=target("series","100");
        Version old=old(target);
        Job job=prepare("already-moved",target,List.of(old));
        JobFile file=repository.all("upgrade_job_files",job.getId(),null,JobFile.class).stream()
                .filter(candidate->"INSTALL".equals(candidate.getAction())).findFirst().orElseThrow();
        job.setState(JobState.INSTALLING); commits.saveJob(job);
        assertThrows(IllegalArgumentException.class,()->commits.resolveCleanup(job.getId(),"KEEP_OLD"));
        Files.copy(Path.of(file.getSource()),Path.of(file.getDestination()));
        file.setState("INSTALLED");
        repository.save("upgrade_job_files",file.getId(),job.getId(),null,file.getState(),1,file);
        assertEquals(JobState.COMPLETED,commits.resolveCleanup(job.getId(),"KEEP_OLD").getState());
        assertEquals(file.getVersionId(),repository.all("upgrade_versions",target.getId(),"ACTIVE",Version.class).get(0).getId());
        assertEquals("SUPERSEDED_RETAINED",storedVersion(old).getState());
        assertTrue(Files.isRegularFile(Path.of(old.getPath())));
    }

    @Test void seasonOneReplacesLegacyNullSeasonAndSeedingOldVersionIsRetired() throws Exception {
        Target target=target("series","100"); Version old=old(target);
        var task=new TorrentsInfo().setId("ordinary").setSavePath("/library").setFilesSupplier(()->List.of("series-old.mkv"));
        var config=ConfigUtil.snapshot();
        config.getUpgrade().getDownloaderMappings().add(new UpgradeSettings.PathMapping("/library",library.toString()));
        ConfigUtil.sync(config);
        when(client.inventory()).thenReturn(DownloaderResult.success(List.of(task)));
        try(var torrent=mockStatic(TorrentUtil.class)) {
            torrent.when(TorrentUtil::client).thenReturn(client);
            Job job=prepare("replace",target,List.of(old));
            commits.commit(job,target);
            assertEquals(JobState.COMPLETED,job.getState()); assertTrue(job.getMessage().contains("做种"));
            verify(client,never()).delete(any(),anyBoolean());
        }
        assertTrue(Files.isRegularFile(Path.of(old.getPath())));
        assertEquals("SUPERSEDED_SEEDING",storedVersion(old).getState()); assertFalse(storedVersion(old).isActive());
        assertEquals(1,repository.get("upgrade_targets",target.getId(),Target.class).orElseThrow().getSeason());
    }

    @Test void negativeVerificationStopsOnlyOwnedTransferAndRemovesItsExactDirectory() throws Exception {
        Target target=target("series","100");
        Job job=new Job(); job.setId("negative"); job.setTargetId(target.getId()); job.setState(JobState.VERIFYING);
        job.setDownloaderType("qBittorrent"); job.setDownloaderIdentity(UpgradeDownloadService.downloaderIdentity(ConfigUtil.snapshot()));
        job.setRemoteTaskId("a".repeat(40));
        Path directory=Files.createDirectories(staging.resolve(".ani-rss-upgrade/negative"));
        Files.writeString(directory.resolve("episode.mkv"),"owned fixture");
        Path neighbor=Files.writeString(directory.resolveSibling("keep.txt"),"neighbor");
        job.setStagingPath(directory.toString()); commits.saveJob(job);
        Release release=new Release(); release.setInfoHash(job.getRemoteTaskId());
        var ownership=new UpgradeOwnershipService();
        ownership.pending(job,release,"/staging/.ani-rss-upgrade/negative"); ownership.activate(job);
        var task=new TorrentsInfo().setId(job.getRemoteTaskId()).setHash(release.getInfoHash()).setSavePath("/staging/.ani-rss-upgrade/negative");
        when(client.inventory()).thenReturn(DownloaderResult.success(List.of(task)));
        when(client.delete(task,false)).thenReturn(DownloaderResult.success(null));
        var scheduler=new UpgradeScheduler(repository,null,null,null,null,null,null,downloads,commits,space,null,null,null,null);
        try(var torrent=mockStatic(TorrentUtil.class)) {
            torrent.when(TorrentUtil::client).thenReturn(client);
            ReflectionTestUtils.invokeMethod(scheduler,"finishNotBetter",job);
        }
        assertEquals(JobState.NOT_BETTER,storedJob(job).getState());
        assertEquals("NOT_BETTER_AFTER_VERIFICATION",storedJob(job).getReasonCode());
        assertFalse(Files.exists(directory)); assertEquals("neighbor",Files.readString(neighbor));
        verify(client).delete(task,false);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans={false,true})
    void successfulCleanupDisposesCopiedSourcesAndPreservesHardLinks(boolean hardLink) throws Exception {
        Target target=target("series","100");
        String id="installed";
        Path directory=Files.createDirectories(staging.resolve(".ani-rss-upgrade").resolve(id));
        Path source=Files.writeString(directory.resolve("episode.mkv"),"new payload");
        Path destination=library.resolve("installed.mkv");
        Job job=new Job(); job.setId(id); job.setTargetId(target.getId()); job.setState(JobState.VERIFYING);
        job.setDownloaderType("qBittorrent"); job.setDownloaderIdentity(UpgradeDownloadService.downloaderIdentity(ConfigUtil.snapshot()));
        job.setRemoteTaskId("b".repeat(40)); job.setStagingPath(directory.toString());
        Release release=attributes(target); release.setInfoHash(job.getRemoteTaskId()); release.setId("release");
        job.setReleaseId(release.getId());
        repository.save("upgrade_releases",release.getId(),target.getId(),null,"ELIGIBLE",1,release);
        var ownership=new UpgradeOwnershipService();
        ownership.pending(job,release,"/staging/.ani-rss-upgrade/"+id); ownership.activate(job);
        JobFile file=new JobFile(); file.setSource(source.toString()); file.setDestination(destination.toString());
        file.setAttributes(release); file.setSize(Files.size(source)); file.setSha256(MediaVerificationService.sha256(source));
        commits.prepare(job,target,List.of(file),List.of());
        if(hardLink) Files.createLink(destination,source); else Files.copy(source,destination);
        file.setState("INSTALLED"); repository.save("upgrade_job_files",file.getId(),job.getId(),null,file.getState(),1,file);
        job.setState(JobState.INSTALLING); commits.saveJob(job);
        var task=new TorrentsInfo().setId(job.getRemoteTaskId()).setHash(release.getInfoHash())
                .setSavePath("/staging/.ani-rss-upgrade/"+id);
        when(client.inventory()).thenReturn(DownloaderResult.success(List.of(task)));
        when(client.delete(task,false)).thenReturn(DownloaderResult.success(null));
        try(var torrent=mockStatic(TorrentUtil.class)) {
            torrent.when(TorrentUtil::client).thenReturn(client);
            commits.commit(job,target);
        }
        assertEquals(JobState.COMPLETED,storedJob(job).getState());
        assertEquals("new payload",Files.readString(destination));
        assertEquals(hardLink,Files.exists(source));
        verify(client,times(hardLink?0:1)).delete(task,false);
    }

    @Test void recoveryRetiresASeedingOldVersionLeftActiveByAnOlderManifest() throws Exception {
        Target target=target("series","100"); Version old=old(target);
        Job job=prepare("legacy",target,List.of(old));
        for(JobFile file:repository.all("upgrade_job_files",job.getId(),null,JobFile.class)) {
            if("INSTALL".equals(file.getAction())) {
                Files.copy(Path.of(file.getSource()),Path.of(file.getDestination()));
                file.setState("INSTALLED");
            } else file.setState("RETAINED_SHARED_SOURCE");
            repository.save("upgrade_job_files",file.getId(),job.getId(),null,file.getState(),1,file);
        }
        job.setState(JobState.INSTALLING); commits.saveJob(job);
        commits.commit(job,target);
        assertEquals(JobState.COMPLETED,storedJob(job).getState());
        assertTrue(Files.exists(Path.of(old.getPath())));
        assertEquals("SUPERSEDED_SEEDING",storedVersion(old).getState());
        assertFalse(storedVersion(old).isActive());
    }

    @Test void submitChecksMissingOrUnusableOutputBeforeCallingTheDownloader() {
        Target target=new Target();
        try(var torrent=mockStatic(TorrentUtil.class)) {
            assertEquals("OUTPUT_ROOT_REQUIRED",assertThrows(IOException.class,()->downloads.submit(new Job(),target,new Release())).getMessage());
            target.setOutputRoot(temporary.resolve("missing-library").toString());
            assertEquals("OUTPUT_ROOT_NOT_ACCESSIBLE",assertThrows(IOException.class,()->downloads.submit(new Job(),target,new Release())).getMessage());
            torrent.verifyNoInteractions();
        }
    }

    private Target target(String id,String subject) {
        var target=new Target(); target.setId(id); target.setSubjectId(subject); target.setLibraryId("lib"); target.setOutputRoot(library.toString());
        repository.save("upgrade_targets",id,"lib",subject+":lib",target.getState(),target.getRevision(),target);
        return target;
    }

    private Version old(Target target) throws IOException {
        Path path=Files.writeString(library.resolve(target.getId()+"-old.mkv"),"old payload");
        Version version=new Version(); version.setId(target.getId()+"-old"); version.setTargetId(target.getId());
        version.setPath(path.toString()); version.setAttributes(attributes(target)); version.setAccessible(true);
        version.setSize(Files.size(path)); version.setModifiedAt(Files.getLastModifiedTime(path).toMillis());
        repository.save("upgrade_versions",version.getId(),target.getId(),null,"ACTIVE",1,version);
        return version;
    }

    private Job prepare(String id,Target target,List<Version> old) throws IOException {
        Path source=Files.writeString(temporary.resolve(id+".mkv"),"new payload");
        JobFile file=new JobFile(); file.setSource(source.toString()); file.setDestination(library.resolve(id+".mkv").toString());
        file.setAttributes(attributes(target)); file.getAttributes().setSeason(1); file.setSize(Files.size(source));
        file.setSha256(MediaVerificationService.sha256(source));
        Job job=new Job(); job.setId(id); job.setTargetId(target.getId()); job.setIdentityKey("test:"+id);
        job.setState(JobState.VERIFYING); job.setPolicyId("policy"); job.setPolicyRevision(1);
        job.setGeneration(ConfigUtil.snapshot().getUpgradeModeRevision());
        commits.prepare(job,target,List.of(file),old);
        return job;
    }

    private Release attributes(Target target) {
        return new ReleaseAnalysisService().parse("Example [01][1080p][CHS][MKV]",target.getSubjectId(),"FIXTURE");
    }

    private Job storedJob(Job job) { return repository.get("upgrade_jobs",job.getId(),Job.class).orElseThrow(); }
    private Version storedVersion(Version version) { return repository.get("upgrade_versions",version.getId(),Version.class).orElseThrow(); }
}
