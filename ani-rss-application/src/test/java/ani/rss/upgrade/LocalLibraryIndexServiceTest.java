package ani.rss.upgrade;

import ani.rss.entity.Config;
import ani.rss.persistence.DatabaseManager;
import ani.rss.upgrade.UpgradeModels.*;
import ani.rss.util.other.ConfigUtil;
import cn.hutool.core.bean.BeanUtil;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LocalLibraryIndexServiceTest {
    @TempDir Path directory;
    private String previousConfig;
    private Config original;
    private UpgradeRepository repository;
    private LocalLibraryIndexService local;
    private UpgradeSettings settings;
    private Path root;
    private Target target;

    @BeforeEach void before() throws Exception {
        previousConfig=System.getProperty("CONFIG");
        System.setProperty("CONFIG",directory.resolve("config").toString());
        DatabaseManager.close();
        original=ConfigUtil.snapshot();
        root=Files.createDirectory(directory.resolve("library"));
        settings=new UpgradeSettings();
        settings.setTvRoot(root.toString());
        settings.setStagingRoot(Files.createDirectory(directory.resolve("staging")).toString());
        ConfigUtil.CONFIG.setUpgrade(settings);
        repository=new UpgradeRepository();
        local=new LocalLibraryIndexService(repository,new LibraryPathMappingService(),new ReleaseAnalysisService());
        target=new Target();
        target.setId("local-target"); target.setLibraryId("LOCAL"); target.setSubjectId("55"); target.setTitle("My Show");
    }

    @AfterEach void after() {
        DatabaseManager.close();
        BeanUtil.copyProperties(original,ConfigUtil.CONFIG);
        if(previousConfig==null) System.clearProperty("CONFIG"); else System.setProperty("CONFIG",previousConfig);
    }

    @Test void adoptsNestedSeasonAndSubtitlesWithOnlyLocalRootsThenRetiresMissingFiles() throws Exception {
        assertTrue(local.isFresh("LOCAL"));
        assertTrue(local.scanStep("LOCAL"));
        assertTrue(repository.get("upgrade_scan_cursors","local:LOCAL",Cursor.class).orElseThrow().getLastSuccess()>0);
        Path show=Files.createDirectory(root.resolve("Different Folder Name"));
        Files.writeString(show.resolve("tvshow.nfo"),"<tvshow><uniqueid type='bangumi'>55</uniqueid><releasegroup>Known Group</releasegroup></tvshow>");
        Path season=Files.createDirectory(show.resolve("Season 01"));
        Path video=Files.writeString(season.resolve("My Show - 01 [1080p].mkv"),"old media");
        Path subtitle=Files.writeString(season.resolve("My Show - 01 [1080p].CHS.ass"),"subtitle");
        Files.writeString(season.resolve(".install-partial.mkv"),"temporary");
        Files.writeString(season.resolve("My Show - 02.mkv.metadata-test"),"temporary");

        List<Version> found=local.adopt(target);
        assertEquals(1,found.size());
        Version old=found.get(0);
        assertEquals("LOCAL_ADOPTED",old.getOrigin());
        assertEquals(1,old.getAttributes().getSeason());
        assertEquals(Set.of("1"),old.getAttributes().getEpisodes());
        assertEquals(1080,old.getAttributes().getResolution());
        assertTrue(old.getAttributes().getGroups().contains("Known Group"));
        assertEquals(show.toString(),target.getOutputDirectory());
        assertEquals(root.toString(),target.getOutputRoot());
        assertEquals(1,repository.coverageMetrics().get("localCollected"));
        Version sub=repository.all("upgrade_versions",target.getId(),"ACTIVE",Version.class).stream()
                .filter(v->"SUBTITLE".equals(v.getKind())).findFirst().orElseThrow();
        assertEquals(Set.of(old.getId()),sub.getRelatedVersionIds());
        local.validateAdopted(old);
        old.setProtectedVersion(true);
        repository.save("upgrade_versions",old.getId(),target.getId(),null,"ACTIVE",1,old);
        assertTrue(local.adopt(target).get(0).isProtectedVersion());
        Files.writeString(video,"replacement contents");
        assertEquals("LOCAL_BASELINE_CHANGED",assertThrows(java.io.IOException.class,()->local.validateAdopted(old)).getMessage());
        Files.delete(video);
        Files.delete(subtitle);
        assertTrue(local.adopt(target).isEmpty());
        assertEquals(2,repository.all("upgrade_versions",target.getId(),"RETIRED",Version.class).size());
        Version retired=repository.get("upgrade_versions",old.getId(),Version.class).orElseThrow();
        assertFalse(retired.isActive());
        assertEquals("RETIRED",retired.getState());
        assertTrue(retired.isProtectedVersion());
    }

    @Test void rejectsAnotherSubjectAndPathsOutsideLocalRoots() throws Exception {
        Path show=Files.createDirectory(root.resolve("My Show"));
        Path season=Files.createDirectory(show.resolve("Season 01"));
        Files.writeString(show.resolve("tvshow.nfo"),"<tvshow><uniqueid type='bangumi'>999</uniqueid></tvshow>");
        Files.writeString(season.resolve("My Show - 01.mkv"),"foreign media");
        assertTrue(local.adopt(target).isEmpty());
        assertEquals(1,repository.counts("upgrade_events").get("EXISTING_NFO_PROVIDER_CONFLICT"));
        Path outside=Files.createDirectory(directory.resolve("outside"));
        target.setOutputDirectory(outside.toString());
        assertThrows(java.io.IOException.class,()->local.adopt(target));
        Version foreign=new Version();
        foreign.setOrigin("LOCAL_ADOPTED");
        foreign.setPath(Files.writeString(outside.resolve("ep.mkv"),"outside").toString());
        assertEquals("LOCAL_BASELINE_CHANGED",assertThrows(java.io.IOException.class,()->local.validateAdopted(foreign)).getMessage());
        assertEquals(true,local.testLocal().get("ready"));
        settings.setStagingRoot(show.toString());
        assertEquals(false,local.testLocal().get("stagingDisjoint"));
        assertEquals(false,local.testLocal().get("ready"));
    }

    @Test void keepsInstalledIdentityAndWritesMissingNfoWithoutContactingEmby() throws Exception {
        Path show=Files.createDirectory(root.resolve("My Show"));
        Path video=Files.writeString(show.resolve("My Show - 01.mkv"),"installed");
        Version installed=new Version();
        installed.setId("installed"); installed.setTargetId(target.getId()); installed.setLibraryId("LOCAL");
        installed.setOrigin("AUTOMATIC_UPGRADE"); installed.setPath(video.toString());
        installed.setAttributes(new ReleaseAnalysisService().parse(video.getFileName().toString(),"55","FIXTURE"));
        repository.save("upgrade_versions",installed.getId(),target.getId(),null,"ACTIVE",1,installed);
        target.setSeason(1);
        assertEquals("installed",local.adopt(target).get(0).getId());
        assertEquals(1,repository.get("upgrade_versions","installed",Version.class).orElseThrow().getAttributes().getSeason());

        var emby=mock(EmbyLibraryIndexService.class);
        new MetadataEnrichmentService(repository,new LibraryPathMappingService(),emby).enrich(target,new Job());
        assertTrue(Files.readString(show.resolve("tvshow.nfo")).contains(">55</uniqueid>"));
        verifyNoInteractions(emby);
    }

    @Test void localBaselineIsValidatedAtCommitPreparationAndCanBeReplacedWithoutEmby() throws Exception {
        ConfigUtil.CONFIG.setUpgradeMode(UpgradeMode.AUTOMATIC).setUpgradeModeRevision(1L).setDownloadToolHost("");
        Path show=Files.createDirectory(root.resolve("My Show"));
        Path oldFile=Files.writeString(show.resolve("My Show - 01 [1080p].mkv"),"original media");
        Version old=local.adopt(target).get(0);
        var paths=new LibraryPathMappingService();
        var emby=mock(EmbyLibraryIndexService.class);
        var commits=new UpgradeCommitService(repository,paths,new SpaceReservationService(),new MediaInventoryRouter(local,emby));
        var policy=new QualityPolicyEngine.Policy();
        policy.setId("policy");
        repository.save("upgrade_policies",policy.getId(),null,null,"ACTIVE",1,policy);
        Job job=new Job();
        job.setId("local-commit"); job.setTargetId(target.getId()); job.setState(JobState.VERIFYING);
        job.setPolicyId(policy.getId()); job.setPolicyRevision(policy.getRevision()); job.setGeneration(1);
        Path source=Files.writeString(Path.of(settings.getStagingRoot()).resolve("new.mkv"),"verified new media");
        Path destination=show.resolve("new.mkv");
        JobFile verified=new JobFile();
        verified.setSource(source.toString()); verified.setDestination(destination.toString());
        verified.setSize(Files.size(source)); verified.setSha256(MediaVerificationService.sha256(source));
        verified.setAttributes(new ReleaseAnalysisService().parse("My Show - 01 [2160p].mkv","55","FIXTURE"));
        Files.writeString(oldFile,"changed since adoption");
        assertEquals("LOCAL_BASELINE_CHANGED",assertThrows(java.io.IOException.class,
                ()->commits.prepare(job,target,List.of(verified),List.of(old))).getMessage());
        Version updated=local.adopt(target).get(0);
        commits.prepare(job,target,List.of(verified),List.of(updated));
        commits.commit(job,target);
        assertEquals(JobState.COMPLETED,job.getState());
        assertEquals("verified new media",Files.readString(destination));
        assertFalse(Files.exists(oldFile));
        assertEquals("RETIRED",repository.get("upgrade_versions",old.getId(),Version.class).orElseThrow().getState());
        verifyNoInteractions(emby);
    }

    @Test void draftOnlyReusesSameOriginKeyAndSealsItsOwnIndex() {
        settings.setEmbyUrl("https://emby.example:443/old");
        settings.setEmbyApiKey("saved-key");
        var emby=new EmbyLibraryIndexService(repository,new LibraryPathMappingService(),new ReleaseAnalysisService());
        var draft=new EmbyConnectionDraft("https://emby.example/new","",List.of("draft-lib"),List.of());
        var empty=JsonParser.parseString("{\"Items\":[],\"TotalRecordCount\":0}").getAsJsonObject();
        try(var http=mockStatic(UpgradeHttp.class,CALLS_REAL_METHODS)) {
            http.when(()->UpgradeHttp.get(anyString(),eq(Map.of("X-Emby-Token","saved-key")))).thenReturn(empty);
            assertEquals(true,emby.test(draft).get("connected"));
            assertTrue(emby.syncWithDraft("draft-lib",draft));
            assertFalse(emby.fresh("draft-lib"));
            assertThrows(IllegalArgumentException.class,()->emby.test(new EmbyConnectionDraft("https://other.example",null,List.of(),List.of())));
            assertEquals("https://emby.example:443/old",ConfigUtil.snapshot().getUpgrade().getEmbyUrl());
        }
        assertEquals(2160,MediaVerificationService.resolutionTier(3840,1600));
        assertEquals(1080,MediaVerificationService.resolutionTier(1920,800));
        assertEquals(800,MediaVerificationService.resolutionTier(0,800));
    }
}
