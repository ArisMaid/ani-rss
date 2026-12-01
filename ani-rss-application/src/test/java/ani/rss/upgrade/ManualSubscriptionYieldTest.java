package ani.rss.upgrade;

import ani.rss.controller.v2.UpgradeController;
import ani.rss.entity.Ani;
import ani.rss.entity.Config;
import ani.rss.persistence.DatabaseManager;
import ani.rss.upgrade.UpgradeModels.*;
import ani.rss.util.other.AniUtil;
import ani.rss.util.other.ConfigUtil;
import cn.hutool.core.bean.BeanUtil;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ManualSubscriptionYieldTest {
    @TempDir Path directory;
    private String previousConfig;
    private Config original;
    private List<Ani> originalSubscriptions;
    private UpgradeRepository repository;
    private UpgradeScheduler scheduler;
    private UpgradeCommitService commits;
    private UpgradeDownloadService downloads;
    private Target target;
    private Release release;

    @BeforeEach void before() {
        previousConfig=System.getProperty("CONFIG");
        System.setProperty("CONFIG",directory.resolve("config").toString());
        DatabaseManager.close();
        original=ConfigUtil.snapshot();
        originalSubscriptions=List.copyOf(AniUtil.ANI_LIST);
        AniUtil.ANI_LIST.clear();
        var settings=new UpgradeSettings();
        settings.setTvRoot(directory.toString());
        ConfigUtil.CONFIG.setUpgrade(settings).setUpgradeMode(UpgradeMode.AUTOMATIC).setUpgradeModeRevision(1L);
        repository=new UpgradeRepository();
        var engine=new QualityPolicyEngine();
        var campaigns=new UpgradeCampaignService(repository,engine);
        var policy=campaigns.savePolicy(null,new QualityPolicyEngine.Policy());
        Campaign campaign=new Campaign();
        campaign.setName("test"); campaign.setLibraryId("LOCAL"); campaign.setPolicyId(policy.getId());
        campaign.setStartDate("2024-01-01"); campaign.setEndDate("2024-12-31"); campaign.setActionMode("AUTO_UPGRADE");
        campaigns.saveCampaign(null,campaign);
        target=new Target();
        target.setId("test-target"); target.setLibraryId("LOCAL"); target.setSubjectId("55"); target.setTitle("Example");
        target.setPremiereDate("2024-05-01"); target.setOutputRoot(directory.toString());
        repository.save("upgrade_targets",target.getId(),"LOCAL","55:LOCAL","MONITORING",1,target);
        release=new ReleaseAnalysisService().parse("[Group] Example - 01 [2160p][CHS][MKV]","55","FIXTURE");
        release.setId("release"); release.setTargetId(target.getId()); release.setInfoHash("e".repeat(40));
        repository.save("upgrade_releases",release.getId(),target.getId(),null,release.getState(),1,release);
        var paths=new LibraryPathMappingService();
        var space=new SpaceReservationService();
        var local=new LocalLibraryIndexService(repository,paths,new ReleaseAnalysisService());
        commits=new UpgradeCommitService(repository,paths,space,local);
        downloads=mock(UpgradeDownloadService.class);
        scheduler=new UpgradeScheduler(repository,campaigns,null,local,mock(ReleaseProvider.class),mock(AiAnalysisClient.class),
                engine,downloads,commits,space,null,null,null,mock(UpgradeNotificationService.class));
    }

    @AfterEach void after() {
        DatabaseManager.close();
        AniUtil.ANI_LIST.clear();
        AniUtil.ANI_LIST.addAll(originalSubscriptions);
        BeanUtil.copyProperties(original,ConfigUtil.CONFIG);
        if(previousConfig==null) System.clearProperty("CONFIG"); else System.setProperty("CONFIG",previousConfig);
    }

    @Test void sameSubjectAcrossDifferentPathsYieldsThenResumesWhenManualSubscriptionStops() throws Exception {
        Ani manual=subscribe("manual","55",true);
        assertFalse(UpgradeFileCoordinator.managed(manual));
        assertEquals("manual",UpgradeFileCoordinator.findActiveManualSubscription("55").orElseThrow().getId());
        scheduler.evaluateTarget(target);
        assertEquals("manual",storedTarget().getYieldedSubscriptionId());
        assertTrue(repository.all("upgrade_jobs",target.getId(),null,Job.class).isEmpty());

        Job queued=queuedUpgrade("pending");
        scheduler.process(queued);
        assertEquals(JobState.PAUSED,queued.getState());
        assertEquals("YIELDED_TO_MANUAL_SUBSCRIPTION",queued.getReasonCode());
        verifyNoInteractions(downloads);

        manual.setEnable(false);
        scheduler.evaluateTarget(storedTarget());
        assertNull(storedTarget().getYieldedSubscriptionId());
        Job resumed=repository.get("upgrade_jobs",queued.getId(),Job.class).orElseThrow();
        assertEquals(JobState.QUEUED,resumed.getState());
        scheduler.process(resumed);
        assertEquals(JobState.DOWNLOADING,resumed.getState());
        verify(downloads).submit(eq(resumed),any(Target.class),any(Release.class));
    }

    @Test void takeoverPersistsAllMatchingDisablementsAndQueuesThePausedWork() throws Exception {
        Ani first=subscribe("one","55",true), second=subscribe("two","55",true);
        Ani other=subscribe("unrelated","556",true);
        Job paused=queuedUpgrade("paused");
        scheduler.process(paused);
        assertEquals(JobState.PAUSED,paused.getState());
        var controller=new UpgradeController(repository,null,null,null,scheduler,commits,null,null,null,null,null);
        var result=controller.takeover(target.getId());
        assertEquals(List.of("one","two"),result.disabledSubscriptionIds());
        assertFalse(first.getEnable());
        assertFalse(second.getEnable());
        assertTrue(other.getEnable());
        var saved=JsonParser.parseString(Files.readString(AniUtil.getAniFile().toPath())).getAsJsonArray();
        assertEquals(2,saved.asList().stream().filter(item->!item.getAsJsonObject().get("enable").getAsBoolean()).count());
        assertNull(result.target().getYieldedSubscriptionId());
        assertNull(storedTarget().getYieldedSubscriptionId());
        assertEquals(JobState.QUEUED,repository.get("upgrade_jobs",paused.getId(),Job.class).orElseThrow().getState());
        assertEquals(JobState.QUEUED,repository.identity("upgrade_jobs","TARGET:"+target.getId(),Job.class).orElseThrow().getState());
    }

    private Ani subscribe(String id,String subject,boolean enable) {
        Ani ani=new Ani().setId(id).setTitle(id).setBgmUrl("https://bgm.tv/subject/"+subject+"?source=test")
                .setEnable(enable).setCustomDownloadPathTemplate(directory.resolve("manual").resolve(id).toString());
        AniUtil.ANI_LIST.add(ani);
        return ani;
    }

    private Job queuedUpgrade(String id) {
        Job job=new Job();
        job.setId(id); job.setTargetId(target.getId()); job.setReleaseId(release.getId()); job.setState(JobState.QUEUED);
        job.setIdentityKey("download:"+target.getId()+":"+release.getInfoHash()+":"+target.getOutputRoot());
        commits.saveJob(job);
        return job;
    }

    private Target storedTarget() {
        return repository.get("upgrade_targets",target.getId(),Target.class).orElseThrow();
    }
}
