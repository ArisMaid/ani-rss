package ani.rss.upgrade;

import ani.rss.controller.v2.UpgradeController;
import ani.rss.entity.*;
import ani.rss.exception.ApiProblemException;
import ani.rss.persistence.DatabaseManager;
import ani.rss.service.MikanService;
import ani.rss.service.TaskCoordinator;
import ani.rss.upgrade.UpgradeModels.*;
import ani.rss.upgrade.UpgradeModels.Campaign.QuarterSelection;
import ani.rss.util.other.ConfigUtil;
import cn.hutool.core.bean.BeanUtil;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CampaignScopeTest {
    @TempDir Path directory;
    private String previousConfig;
    private Config original;
    private UpgradeRepository repository;
    private MikanService source;
    private SubjectCatalogProvider subjects;
    private UpgradeCampaignService campaigns;
    private QualityPolicyEngine.Policy policy;
    private UpgradeScheduler scheduler;
    private ReleaseProvider releases;
    private TaskCoordinator coordinator;

    @BeforeEach void before() {
        previousConfig=System.getProperty("CONFIG");
        System.setProperty("CONFIG",directory.resolve("config").toString());
        DatabaseManager.close();
        original=ConfigUtil.snapshot();
        var settings=new UpgradeSettings();
        settings.setTvRoot(directory.toString());
        ConfigUtil.CONFIG.setUpgrade(settings).setMikanHost(null).setUpgradeMode(UpgradeMode.AUTOMATIC);
        repository=new UpgradeRepository();
        source=mock(MikanService.class);
        var mikan=new MikanQuarterCatalog(source,repository);
        var engine=new QualityPolicyEngine();
        subjects=new SubjectCatalogProvider(repository,mikan);
        campaigns=new UpgradeCampaignService(repository,engine,mikan);
        policy=new QualityPolicyEngine.Policy();
        policy.setDimensions(List.of(QualityPolicyEngine.Dimension.RESOLUTION));
        policy.setRequireChinese(false);
        policy=campaigns.savePolicy(null,policy);
        releases=mock(ReleaseProvider.class);
        coordinator=mock(TaskCoordinator.class);
        when(coordinator.enterWork()).thenReturn(true);
        var paths=new LibraryPathMappingService();
        var space=new SpaceReservationService();
        var local=new LocalLibraryIndexService(repository,paths,new ReleaseAnalysisService());
        scheduler=new UpgradeScheduler(repository,campaigns,subjects,local,releases,mock(AiAnalysisClient.class),engine,
                mock(UpgradeDownloadService.class),new UpgradeCommitService(repository,paths,space,local),space,coordinator,
                new SubjectEpisodeResolver(repository,subjects),null,mock(UpgradeNotificationService.class));
    }

    @AfterEach void after() {
        DatabaseManager.close();
        BeanUtil.copyProperties(original,ConfigUtil.CONFIG);
        if(previousConfig==null) System.clearProperty("CONFIG"); else System.setProperty("CONFIG",previousConfig);
    }

    @Test void multiQuarterScanMergesEntriesAndKeepsTheFirstOccurrence() {
        when(source.catalog(any())).thenAnswer(call -> {
            Mikan.Season selection=call.getArgument(0);
            return switch (Objects.toString(selection.getSeason(),"")) {
                case "秋" -> directory("秋",2,3);
                case "春" -> directory("春",1,2,4);
                default -> directory("秋");
            };
        });
        Campaign campaign=campaign("QUARTER",null);
        campaign.setMikanQuarters(List.of(new QuarterSelection(2024,"春"),new QuarterSelection(2024,"秋")));
        Campaign saved=campaigns.saveCampaign(campaign.getId(),campaign);
        try(var http=mockStatic(UpgradeHttp.class,CALLS_REAL_METHODS)) {
            stubTitle(http,1,"2019-01-01");
            stubTitle(http,2,"2024-09-29");
            stubTitle(http,3,"2024-04-02");
            stubTitle(http,4,"2024-04-03");
            assertFalse(subjects.scanStep(saved));
            Cursor snapshot=repository.get("upgrade_scan_cursors","mikan-catalog:"+saved.getId(),Cursor.class).orElseThrow();
            assertEquals(List.of("2","3","1","4"),snapshot.getMikanEntries().stream().map(MikanCatalogEntry::getMikanId).toList());
            assertEquals("秋 Show 2",snapshot.getMikanEntries().get(0).getTitle());
            assertEquals(3,snapshot.getOffset());
            assertTrue(subjects.scanStep(saved));
            Target previous=repository.identity("upgrade_targets","101:LOCAL",Target.class).orElseThrow();
            assertTrue(previous.getRssUrls().isEmpty());
            assertTrue(campaigns.eligible(previous));
            assertEquals(4,repository.all("upgrade_targets",null,null,Target.class).size());
            http.verify(()->UpgradeHttp.getText("https://mikanani.me/Home/Bangumi/2"),times(1));
            http.verify(()->UpgradeHttp.post(anyString(),anyMap(),any()),never());
        }
    }

    @Test void currentSeasonIsRejectedOnSaveButReadsAsQuarter() {
        Campaign legacy=new Campaign();
        legacy.setId("legacy");
        legacy.setName("旧任务");
        legacy.setScopeMode("CURRENT_SEASON");
        legacy.setCatalogSource("MIKAN");
        assertEquals("QUARTER",legacy.effectiveScopeMode());
        assertEquals("目录范围无效",assertThrows(IllegalArgumentException.class,()->campaigns.saveCampaign(null,legacy)).getMessage());
        assertThrows(IllegalArgumentException.class,()->subjects.scanStep(legacy));
        assertTrue(repository.get("upgrade_scan_cursors","mikan-catalog:legacy",Cursor.class).isEmpty());
        verifyNoInteractions(source);
    }

    @Test void fixedQuarterTrustsEarlyAndCrossSeasonMembershipAndCanExcludeWithoutSubjectLookup() {
        when(source.catalog(any())).thenReturn(directory("秋",1,2,3));
        Campaign campaign=campaign("QUARTER",null);
        assertEquals("ARCHIVE_ONCE",campaign.effectiveActionMode());
        campaign.setExcludedMikanIds(Set.of("3"));
        Campaign saved=campaigns.saveCampaign(campaign.getId(),campaign);
        try(var http=mockStatic(UpgradeHttp.class,CALLS_REAL_METHODS)) {
            stubTitle(http,1,"2024-09-29");
            stubTitle(http,2,"2024-04-01");
            assertTrue(subjects.scanStep(saved));
            for(String subject:List.of("101","102"))
                assertTrue(campaigns.eligible(repository.identity("upgrade_targets",subject+":LOCAL",Target.class).orElseThrow()));
            http.verify(()->UpgradeHttp.getText("https://mikanani.me/Home/Bangumi/3"),never());
            http.verify(()->UpgradeHttp.post(anyString(),anyMap(),any()),never());
        }
        saved.setExcludedMikanIds(Set.of("1","3"));
        campaigns.saveCampaign(saved.getId(),saved);
        assertFalse(campaigns.eligible(repository.identity("upgrade_targets","101:LOCAL",Target.class).orElseThrow()));
    }

    @Test void dateSearchReturnsToMonthlyPagingAndFiltersPlatforms() {
        Campaign campaign=campaign("DATE_RANGE","AUTO_UPGRADE");
        campaign.setAllowedTypes(Set.of("TV"));
        campaign.setStartDate("2024-01-31");
        campaign.setEndDate("2024-02-29");
        Campaign saved=campaigns.saveCampaign(campaign.getId(),campaign);
        try(var http=mockStatic(UpgradeHttp.class,CALLS_REAL_METHODS)) {
            http.when(()->UpgradeHttp.post(anyString(),anyMap(),any())).thenReturn(
                    JsonParser.parseString("{\"total\":1000,\"data\":[]}").getAsJsonObject(),
                    JsonParser.parseString("{\"total\":0,\"data\":[]}").getAsJsonObject(),
                    JsonParser.parseString("""
                            {"total":2,"data":[{"id":101,"name":"TV","platform":"TV","date":"2024-02-02"},
                            {"id":102,"name":"WEB","platform":"WEB","date":"2024-02-02"}]}
                            """).getAsJsonObject());
            assertFalse(subjects.scanStep(saved));
            assertFalse(subjects.scanStep(saved));
            Cursor cursor=repository.get("upgrade_scan_cursors","catalog:"+saved.getId(),Cursor.class).orElseThrow();
            assertEquals("2024-02-01",cursor.getShard());
            assertFalse(cursor.isDaily());
            assertTrue(subjects.scanStep(saved));
            assertTrue(repository.identity("upgrade_targets","101:LOCAL",Target.class).isPresent());
            assertTrue(repository.identity("upgrade_targets","102:LOCAL",Target.class).isEmpty());
        }
    }

    @Test void archiveOnlyQueuesMissingChaptersAndAutomaticQualityWakesOnRuleRevision() {
        Campaign archive=campaign("DATE_RANGE","ARCHIVE_ONCE");
        Target target=target("t");
        saveVersion(target,"old",1,1080);
        saveRelease(target,"a",1,2160);
        saveRelease(target,"b",2,2160);
        scheduler.evaluateTarget(target);
        assertEquals(List.of("b"),repository.all("upgrade_jobs",target.getId(),null,Job.class).stream().map(Job::getReleaseId).toList());
        saveVersion(target,"second",2,2160);
        scheduler.evaluateTarget(target);
        assertTrue(target.isReachedTopQuality());
        assertTrue(target.getNextScan()>System.currentTimeMillis()+86_400_000L);
        archive.setActionMode("AUTO_UPGRADE");
        campaigns.saveCampaign(archive.getId(),archive);
        target.getChapterAirDates().put("NORMAL:1",LocalDate.now().minusDays(15).toString());
        assertFalse(SubjectEpisodeResolver.updateFinished(target));
        target.getChapterAirDates().put("NORMAL:2",LocalDate.now().minusDays(10).toString());
        assertTrue(SubjectEpisodeResolver.updateFinished(target));
        scheduler.evaluateTarget(target);
        assertFalse(target.isReachedTopQuality());
        saveVersion(target,"old",1,2160);
        scheduler.evaluateTarget(target);
        assertTrue(target.isReachedTopQuality());
        assertEquals(policy.getId()+":1",target.getTopQualityPolicyFingerprint());
        Cursor catalog=new Cursor();
        catalog.setId("catalog:"+archive.getId()); catalog.setComplete(true); catalog.setLastSuccess(System.currentTimeMillis());
        repository.save("upgrade_scan_cursors",catalog.getId(),archive.getId(),null,"COMPLETE",1,catalog);
        scheduler.recover();
        scheduler.tick();
        assertTrue(repository.identity("upgrade_jobs","TARGET:"+target.getId(),Job.class).isEmpty());
        policy.setResolutions(List.of(1080,2160));
        campaigns.savePolicy(policy.getId(),policy);
        assertTrue(repository.dueTargets(System.currentTimeMillis(),20).stream().anyMatch(t->t.getId().equals(target.getId())));
        scheduler.tick();
        assertEquals(JobState.QUEUED,repository.identity("upgrade_jobs","TARGET:"+target.getId(),Job.class).orElseThrow().getState());
    }

    @Test void disabledCatalogClosesAndSoftDeletionPreservesTargetsAndBindings() throws Exception {
        Campaign campaign=campaign("DATE_RANGE","AUTO_UPGRADE");
        Target target=subjects.accept(campaign,subject(1,"2024-02-01"),"BANGUMI_SEARCH");
        var controller=new UpgradeController(repository,null,campaigns,null,scheduler,null,null,null,null,null,null);
        assertEquals(409,assertThrows(ApiProblemException.class,()->controller.deleteCampaign(campaign.getId(),0)).status().value());
        Job queued=scheduler.enqueue("CATALOG",campaign.getId());
        controller.deleteCampaign(campaign.getId(),campaign.getRevision());
        assertTrue(controller.campaigns().isEmpty());
        assertThrows(IllegalArgumentException.class,()->controller.scan(campaign.getId()));
        scheduler.process(queued);
        assertEquals(JobState.COMPLETED,queued.getState());
        assertEquals("DELETED",repository.get("upgrade_campaigns",campaign.getId(),Campaign.class).orElseThrow().getState());
        assertTrue(repository.get("upgrade_targets",target.getId(),Target.class).isPresent());
        assertTrue(repository.includedBinding(target.getId(),campaign.getId()).isPresent());
    }

    @Test void dueWindowMovesPastIneligibleTargetsAndDoesNotReplayCompletedUpgradeOnRecovery() {
        for(int i=0;i<21;i++) {
            Target target=target(String.format("target-%02d",i));
            target.setSubjectId(Integer.toString(100+i));
            repository.save("upgrade_targets",target.getId(),target.getLibraryId(),null,"MONITORING",1,target);
        }
        Job historical=new Job();
        historical.setId("historical"); historical.setTargetId("history-without-target"); historical.setState(JobState.COMPLETED);
        repository.save("upgrade_jobs",historical.getId(),historical.getTargetId(),null,"COMPLETED",1,historical);
        scheduler.recover();
        assertTrue(repository.identity("upgrade_jobs","METADATA:history-without-target",Job.class).isEmpty());
        scheduler.tick();
        assertEquals(List.of("target-20"),repository.dueTargets(System.currentTimeMillis(),20).stream().map(Target::getId).toList());
        scheduler.tick();
        assertTrue(repository.dueTargets(System.currentTimeMillis(),20).isEmpty());
    }

    private Campaign campaign(String scope,String action) {
        Campaign campaign=new Campaign();
        campaign.setName(scope);
        campaign.setScopeMode(scope);
        campaign.setActionMode(action);
        campaign.setPolicyId(policy.getId());
        campaign.setLibraryId("LOCAL");
        if("QUARTER".equals(scope)) { campaign.setMikanYear(2024); campaign.setMikanSeason("秋"); }
        if("DATE_RANGE".equals(scope)) { campaign.setStartDate("2024-01-01"); campaign.setEndDate("2024-12-31"); }
        return campaigns.saveCampaign(null,campaign);
    }

    private static Mikan directory(String season,int... ids) {
        List<MikanInfo> entries=Arrays.stream(ids).mapToObj(id->new MikanInfo().setTitle(season+" Show "+id).setUrl("https://mikanani.me/Home/Bangumi/"+id)).toList();
        return new Mikan().setSeasons(List.of(new Mikan.Season().setYear(2024).setSeason("春"),
                new Mikan.Season().setYear(2024).setSeason(season).setSelect(true)))
                .setWeeks(List.of(new Mikan.Week().setItems(entries).setWeekLabel("TV")));
    }

    private static void stubTitle(org.mockito.MockedStatic<UpgradeHttp> http,int id,String date) {
        http.when(()->UpgradeHttp.getText("https://mikanani.me/Home/Bangumi/"+id))
                .thenReturn("<div class='bangumi-info'><a href='https://bgm.tv/subject/"+(100+id)+"'>Bangumi</a></div>");
        http.when(()->UpgradeHttp.get(endsWith("/v0/subjects/"+(100+id)),anyMap())).thenReturn(subject(id,date));
    }

    private static JsonObject subject(int id,String date) {
        JsonObject subject=new JsonObject();
        subject.addProperty("id",100+id); subject.addProperty("name","Show "+id);
        subject.addProperty("platform","TV"); subject.addProperty("type",2); subject.addProperty("date",date);
        return subject;
    }

    private Target target(String id) {
        Target target=new Target();
        target.setId(id); target.setSubjectId("42"); target.setTitle("Show"); target.setLibraryId("LOCAL");
        target.setOutputRoot(directory.toString()); target.setPremiereDate("2024-03-01");
        target.getChapterTypes().put("NORMAL:1","NORMAL"); target.getChapterTypes().put("NORMAL:2","NORMAL");
        return target;
    }

    private void saveVersion(Target target,String id,int episode,int resolution) {
        Version version=new Version();
        version.setId(id); version.setTargetId(target.getId()); version.setAttributes(media(target,episode,resolution));
        repository.save("upgrade_versions",id,target.getId(),null,"ACTIVE",1,version);
    }

    private void saveRelease(Target target,String id,int episode,int resolution) {
        Release release=media(target,episode,resolution);
        release.setId(id); release.setTargetId(target.getId()); release.setInfoHash(id.repeat(40));
        repository.save("upgrade_releases",id,target.getId(),null,release.getState(),1,release);
    }

    private static Release media(Target target,int episode,int resolution) {
        Release release=new Release();
        release.setSubjectId(target.getSubjectId()); release.setTitle("Show "+episode);
        release.getEpisodes().add(Integer.toString(episode)); release.setContainer("mkv"); release.setResolution(resolution);
        return release;
    }
}
