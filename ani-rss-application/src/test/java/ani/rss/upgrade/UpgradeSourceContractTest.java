package ani.rss.upgrade;

import ani.rss.commons.GsonStatic;
import ani.rss.entity.Config;
import ani.rss.persistence.DatabaseManager;
import ani.rss.upgrade.UpgradeModels.*;
import ani.rss.util.other.ConfigUtil;
import cn.hutool.core.bean.BeanUtil;
import com.google.gson.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UpgradeSourceContractTest {
    @Test void commonEnglishFragmentsAndNumericFansubNamesCannotCreateFalseIdentityOrEpisodes() {
        Target target=new Target(); target.setTitle("GREATEST");
        assertFalse(ReleaseProvider.verifiedTitle(target,"[7³ACG] Possibly the Greatest Alchemist of All Time S01 [1080p][CHS]"));
        target.setTitle("PARADISE！"); assertFalse(ReleaseProvider.verifiedTitle(target,"[A] Kaitou Tenshi Twin Angel: Kyun Kyun Tokimeki Paradise!! [01-12][1080p][CHS]"));
        target.setTitle("Blue Box"); assertTrue(ReleaseProvider.verifiedTitle(target,"[A] Blue Box - 01 [1080p][CHS]"));
        assertEquals(Set.of("3"),new ReleaseAnalysisService().parse("[7³ACG] Example - 03 [1080p][CHS]","100","RSS").getEpisodes());
        var wrong=new ReleaseAnalysisService().parse("[A] Example - 01 [1080p][CHS]","100","RSS"); wrong.getEvidence().add(new Evidence("SOURCE_IDENTITY_REJECTED","identity","other work"));
        assertEquals(QualityPolicyEngine.Verdict.IDENTITY_CONFLICT,new QualityPolicyEngine().evaluate(new QualityPolicyEngine.Policy(),wrong,null).verdict());
    }
    @Test void aMixedFeedRetainsOnlyTheExactSeriesAndRechecksStoredCandidates() {
        var repository=new UpgradeRepository();
        var parser=new ReleaseAnalysisService();
        var provider=new ReleaseProvider(repository,parser);
        Target target=new Target(); target.setId("target"); target.setSubjectId("42"); target.setTitle("Blue Box");
        String url="https://example.test/mixed"; target.setRssUrls(List.of(url));
        var sequel=new ani.rss.util.other.ItemsUtil.RawRelease("b","[Group] Blue Box Returns S01E01 [1080p]","magnet:?xt=urn:btih:"+"b".repeat(40));
        var match=new ani.rss.util.other.ItemsUtil.RawRelease("a","[Group] Blue Box S01E01 [720p]","magnet:?xt=urn:btih:"+"a".repeat(40));
        try(var feeds=mockStatic(ani.rss.util.other.ItemsUtil.class)) {
            feeds.when(()->ani.rss.util.other.ItemsUtil.getItemsRaw(url)).thenReturn(List.of(sequel,match));
            provider.rss(target);
        }
        assertEquals(List.of(match.title()),repository.all("upgrade_releases","target",null,Release.class).stream().map(Release::getTitle).toList());
        Release legacy=parser.parse(sequel.title(),"42","RSS"); legacy.setTargetId("target"); legacy.setSourceId("legacy");
        provider.accept(legacy); provider.refreshStoredEvidence(target);
        Release stored=repository.get("upgrade_releases",legacy.getId(),Release.class).orElseThrow();
        assertTrue(stored.getEvidence().stream().anyMatch(e->"SOURCE_IDENTITY_REJECTED".equals(e.getSource())));
    }
    @Test void actualTraditionalExternalSubtitleOverridesTheSimplifiedDeclarationInTheInstallManifest() throws Exception {
        var verification=new MediaVerificationService(); Assumptions.assumeTrue(verification.available("ffmpeg")&&verification.available("ffprobe"));
        Path video=directory.resolve("Example - 01.mkv"),subtitle=directory.resolve("Example - 01.cht.srt");
        Files.writeString(subtitle,"1\n00:00:00,000 --> 00:00:06,000\n這裡還有這麼多讓我們說不完的話。\n");
        MediaVerificationService.run(List.of("ffmpeg","-v","error","-nostdin","-f","lavfi","-i","color=c=black:s=1920x1080:r=5","-t","6","-c:v","libx264","-threads","1",video.toString()),30,100000);
        ConfigUtil.CONFIG.getUpgrade().setDownloaderMappings(List.of(new UpgradeSettings.PathMapping(directory.toString(),directory.toString())));
        Release release=new ReleaseAnalysisService().parse("[A] Example - 01 [1080p][CHS][外挂][MKV]","100","TEST"); release.setInfoHash("a".repeat(40));
        Target target=new Target(); target.setId("t"); target.setSubjectId("100"); target.setTitle("Example"); target.setOutputRoot(directory.resolve("library").toString());
        var task=mock(ani.rss.entity.torrent.TorrentsInfo.class); when(task.finished()).thenReturn(true); when(task.getSavePath()).thenReturn(directory.toString()); when(task.getFilesSupplier()).thenReturn(()->List.of(video.getFileName().toString(),subtitle.getFileName().toString()));
        var service=new UpgradeDownloadService(new UpgradeRepository(),new LibraryPathMappingService(),verification,new ReleaseAnalysisService(),new SpaceReservationService());
        Release actual=service.verify(new Job(),target,release,task).stream().filter(f->"VIDEO".equals(f.getKind())).findFirst().orElseThrow().getAttributes();
        assertEquals(Set.of("CHT"),actual.getLanguages()); assertEquals(1080,actual.getResolution());
        var requiresSimplified=new QualityPolicyEngine.Policy();
        requiresSimplified.setRequiredLanguages(Set.of("CHS"));
        assertEquals(QualityPolicyEngine.Verdict.REJECTED,new QualityPolicyEngine().evaluate(requiresSimplified,actual,null).verdict());
    }
    @Test void verifiedSecondSeasonCannotBeRenamedAsSeasonOneWhenTargetSeasonIsUnset() throws Exception {
        Path downloads=Files.createDirectory(directory.resolve("downloads")),library=Files.createDirectory(directory.resolve("library"));
        Path video=Files.writeString(downloads.resolve("Example S02E10 [1080p][CHS].mkv"),"naming fixture");
        var settings=ConfigUtil.CONFIG.getUpgrade(); settings.setDownloaderMappings(List.of(new UpgradeSettings.PathMapping(downloads.toString(),downloads.toString()))); settings.setTvRoot(library.toString()); ConfigUtil.CONFIG.setRenameTemplate("${title} S${seasonFormat}E${episodeFormat}");
        var parser=new ReleaseAnalysisService(); Release release=parser.parse(video.getFileName().toString(),"100","TEST"); release.setInfoHash("a".repeat(40));
        Target target=new Target(); target.setId("t"); target.setSubjectId("100"); target.setTitle("Example"); target.setOutputRoot(library.toString()); assertNull(target.getSeason());
        var task=mock(ani.rss.entity.torrent.TorrentsInfo.class); when(task.finished()).thenReturn(true); when(task.getSavePath()).thenReturn(downloads.toString()); when(task.getFilesSupplier()).thenReturn(()->List.of(video.getFileName().toString()));
        var verifier=mock(MediaVerificationService.class); when(verifier.verify(eq(video),any(Release.class),eq(settings))).thenReturn(new MediaVerificationService.Verified(release,Files.size(video),Files.getLastModifiedTime(video).toMillis(),null,MediaVerificationService.sha256(video)));
        var service=new UpgradeDownloadService(new UpgradeRepository(),new LibraryPathMappingService(),verifier,parser,new SpaceReservationService());
        var installed=service.verify(new Job(),target,release,task).get(0);
        assertTrue(installed.getDestination().contains("S02E10"));
        assertEquals(2,installed.getAttributes().getSeason());
    }
    @Test void aBatchSkipsUnlistedExtraFilesAndStillRequiresAllDeclaredEpisodes() throws Exception {
        Path downloads=Files.createDirectory(directory.resolve("batch"));
        Path normal=Files.writeString(downloads.resolve("Example [01].mkv"),"normal");
        Path extra=Files.writeString(downloads.resolve("Example [00].mkv"),"extra");
        var settings=ConfigUtil.CONFIG.getUpgrade();
        settings.setDownloaderMappings(List.of(new UpgradeSettings.PathMapping(downloads.toString(),downloads.toString())));
        var parser=new ReleaseAnalysisService();
        var release=parser.parse("Example [01][1080p][CHS][MKV]","100","TEST");
        release.setInfoHash("a".repeat(40));
        var target=new Target(); target.setId("t"); target.setSubjectId("100"); target.setTitle("Example");
        target.setOutputRoot(directory.toString());
        var job=new Job(); job.setId("batch-job");
        var task=mock(ani.rss.entity.torrent.TorrentsInfo.class);
        when(task.finished()).thenReturn(true);
        when(task.getSavePath()).thenReturn(downloads.toString());
        when(task.getFilesSupplier()).thenReturn(()->List.of(extra.getFileName().toString(),normal.getFileName().toString()));
        var verifier=mock(MediaVerificationService.class);
        when(verifier.verify(eq(normal),any(Release.class),eq(settings))).thenReturn(
                new MediaVerificationService.Verified(release,Files.size(normal),Files.getLastModifiedTime(normal).toMillis(),null,MediaVerificationService.sha256(normal)));
        var repository=new UpgradeRepository();
        var service=new UpgradeDownloadService(repository,new LibraryPathMappingService(),verifier,parser,new SpaceReservationService());
        var files=service.verify(job,target,release,task);
        assertEquals(1,files.size());
        assertEquals(1,files.get(0).getAttributes().getSeason());
        assertEquals(1,repository.all("upgrade_events",job.getId(),"BATCH_FILE_SKIPPED",Map.class).size());
        verify(verifier,never()).verify(eq(extra),any(),any());
    }

    @Test void rawRssExtractsTorrentLinksAndNestedMagnets() {
        var entries=ani.rss.util.other.ItemsUtil.parseRaw("""
                <rss><channel>
                  <item><title>pack</title><link>https://feed.example/file.TORRENT?token=x</link></item>
                  <item><title>episode</title><torrent><magneturi>magnet:?xt=urn:btih:abc</magneturi></torrent></item>
                </channel></rss>
                """);
        assertEquals(2,entries.size());
        assertEquals("https://feed.example/file.TORRENT?token=x",entries.get(0).enclosure());
        assertEquals("magnet:?xt=urn:btih:abc",entries.get(1).enclosure());
    }

    @Test void standbyRssBatchSurvivesGlobalFiltersAndMissingHashesResumeAfterTheBudget() {
        var repository=new UpgradeRepository();
        var provider=new ReleaseProvider(repository,new ReleaseAnalysisService());
        var target=new Target(); target.setId("standby"); target.setSubjectId("42"); target.setTitle("Blue Box");
        String feed="https://feed.example/standby";
        var subscription=new ani.rss.entity.Ani().setBgmUrl("https://bgm.tv/subject/42").setGlobalExclude(true)
                .setStandbyRssList(List.of(new ani.rss.entity.StandbyRss().setUrl(feed)));
        var entries=new StringBuilder("<rss><channel>");
        for(int i=1;i<=9;i++) entries.append("<item><title>[A] Blue Box [01-02][BD][1080p] 合集</title><link>https://feed.example/")
                .append(i).append(".torrent</link></item>");
        String xml=entries.append("</channel></rss>").toString();
        target.getVerifiedRssUrls().add(feed);
        ConfigUtil.CONFIG.setExclude(List.of("合集","720[Pp]"));
        var calls=new java.util.concurrent.atomic.AtomicInteger();
        ani.rss.util.other.AniUtil.ANI_LIST.add(subscription);
        try(var http=mockStatic(UpgradeHttp.class)) {
            http.when(()->UpgradeHttp.resourceUrl(feed)).thenReturn(feed);
            http.when(()->UpgradeHttp.string(any(),eq("releaseId"))).thenCallRealMethod();
            http.when(()->UpgradeHttp.getText(feed)).thenReturn(xml);
            for(int i=1;i<=9;i++) {
                int marker=i;
                String url="https://feed.example/"+i+".torrent";
                http.when(()->UpgradeHttp.getTorrent(url)).thenAnswer(invocation->{
                    calls.incrementAndGet();
                    return ("d4:infod6:lengthi12e4:name5:"+marker+".mkv6:pieces20:12345678901234567890ee")
                            .getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
                });
            }
            provider.rss(target);
            assertEquals(8,calls.get());
            assertEquals(8,repository.all("upgrade_releases",target.getId(),null,Release.class).stream().filter(r->r.getInfoHash()!=null).count());
            provider.rss(target);
            assertEquals(9,calls.get());
            assertEquals(9,repository.all("upgrade_releases",target.getId(),null,Release.class).size());
            assertEquals(9,repository.all("upgrade_releases",target.getId(),null,Release.class).stream()
                    .filter(r->r.getInfoHash()!=null&&Set.of("1","2").equals(r.getEpisodes())).count());
        } finally { ani.rss.util.other.AniUtil.ANI_LIST.remove(subscription); }
    }

    @Test void rssFailureIsAuditableAndOnlySuccessfulReadsReceiveTheShortCache() {
        var repository=new UpgradeRepository(); var provider=new ReleaseProvider(repository,new ReleaseAnalysisService());
        Target target=new Target(); target.setId("rss-target"); target.setSubjectId("100"); String url="https://mikan.example/RSS/Bangumi?bangumiId=1"; target.getRssUrls().add(url);
        try(var feeds=mockStatic(ani.rss.util.other.ItemsUtil.class)) {
            feeds.when(()->ani.rss.util.other.ItemsUtil.getItemsRaw(url)).thenThrow(new IllegalStateException("offline")); provider.rss(target);
            Cursor failed=repository.all("upgrade_scan_cursors",target.getId(),null,Cursor.class).get(0); assertFalse(failed.isComplete()); assertEquals(0,failed.getLastSuccess()); assertNotNull(failed.getError());
            feeds.when(()->ani.rss.util.other.ItemsUtil.getItemsRaw(url)).thenReturn(List.of()); provider.rss(target); provider.rss(target);
            Cursor recovered=repository.get("upgrade_scan_cursors",failed.getId(),Cursor.class).orElseThrow(); assertTrue(recovered.isComplete()); assertNull(recovered.getError()); assertTrue(recovered.getLastSuccess()>0);
            feeds.verify(()->ani.rss.util.other.ItemsUtil.getItemsRaw(url),times(2));
        }
    }
    @Test void mikanTorrentUrlsAndAttachedRevisionEpisodesAreRecognized() {
        String hash="ABCDEF0123456789ABCDEF0123456789ABCDEF01";
        assertEquals(hash.toLowerCase(Locale.ROOT),ReleaseAnalysisService.canonicalHash("https://mikanani.me/Download/20260701/"+hash+".torrent?token=x"));
        assertNull(ReleaseAnalysisService.canonicalHash("https://example.test/"+hash+".torrent.exe"));
        assertEquals(Set.of("3"),new ReleaseAnalysisService().parse("[A] Example 〖2026〗 - 03 [1080p][CHS]","100","RSS").getEpisodes());
        var parser=new ReleaseAnalysisService();
        assertEquals(1080,parser.parse("[A] Example [19 - 总第85][1080P_AVC_AAC][简繁日内封PGS]","100","RSS").getResolution());
        assertEquals(Set.of("1","2","3"),parser.parse("[A] Example (01-03Fin WEBRIP 1080p AVC AAC 简中)","100","RSS").getEpisodes());
        assertEquals(Set.of("1","2","3"),parser.parse("[A] Example [01-03Fin][1080p][CHS]","100","RSS").getEpisodes());
        assertEquals(Set.of("3"),parser.parse("[A] Example -3[1080p][简日内嵌]","100","RSS").getEpisodes());
        assertEquals(Set.of("CHS","CHT"),parser.parse("[A] Example - 01 [1080p][繁简中字]","100","RSS").getLanguages());
        for(String episode:List.of(" - 01v2 ","[01v2]","〖01v2〗")) {
            Release r=new ReleaseAnalysisService().parse("[绿茶字幕组&LoliHouse] Example"+episode+"[1080p][简繁日内封]","100","RSS");
            assertEquals(Set.of("1"),r.getEpisodes()); assertEquals(2,r.getCorrection()); assertTrue(r.getLanguages().contains("CHS"));
        }
    }
    @Test void storedRssEvidenceIsRepairedAndMergedWithoutLosingCorrections() {
        var repository=new UpgradeRepository(); var provider=new ReleaseProvider(repository,new ReleaseAnalysisService());
        Target target=new Target(); target.setId("t"); target.setSubjectId("100");
        String hash="a".repeat(40);
        Release canonical=new ReleaseAnalysisService().parse("[A] Example - 01v2 [1080p][CHS]","100","ANIMEGARDEN");
        canonical.setTargetId("t"); canonical.setSourceId("garden-1"); canonical.setInfoHash(hash); canonical.setEpisodes(new TreeSet<>()); provider.accept(canonical);
        Release rss=new ReleaseAnalysisService().parse(canonical.getTitle(),"100","RSS"); rss.setTargetId("t"); rss.setSourceId("rss-1"); rss.setTorrentUrl("https://mikanani.me/Download/"+hash+".torrent"); rss.setEpisodes(new TreeSet<>()); provider.accept(rss);
        provider.refreshStoredEvidence(target);
        assertEquals(1,repository.all("upgrade_releases","t",null,Release.class).stream().filter(r->!"MERGED".equals(r.getState())).count());
        Release repaired=repository.identity("upgrade_releases","t:"+hash,Release.class).orElseThrow(); assertEquals(Set.of("1"),repaired.getEpisodes());
        repaired.setEpisodes(new TreeSet<>()); repaired.getEvidence().add(new Evidence("USER_CORRECTION","episodes","intentionally unresolved")); provider.accept(repaired);
        provider.refreshStoredEvidence(target); assertTrue(repository.get("upgrade_releases",repaired.getId(),Release.class).orElseThrow().getEpisodes().isEmpty());
        Release incoming=new ReleaseAnalysisService().parse(canonical.getTitle(),"100","RSS"); incoming.setTargetId("t"); incoming.setSourceId("rss-2"); incoming.setInfoHash(hash); provider.accept(incoming);
        assertTrue(repository.get("upgrade_releases",repaired.getId(),Release.class).orElseThrow().getEpisodes().isEmpty());
        Release batch=new ReleaseAnalysisService().parse("[A] Example [01-03Fin][1080p][CHS]","100","RSS"); batch.setTargetId("t"); batch.setSourceId("legacy-batch"); batch.setEpisodes(new TreeSet<>(Set.of("1"))); provider.accept(batch);
        provider.refreshStoredEvidence(target); assertEquals(Set.of("1","2","3"),repository.get("upgrade_releases",batch.getId(),Release.class).orElseThrow().getEpisodes());
    }
    @Test void gardenSingleGroupMetadataPreservesCorroboratedJointTitleCredits() {
        var repository=new UpgradeRepository(); var provider=new ReleaseProvider(repository,new ReleaseAnalysisService());
        Target target=new Target(); target.setId("joint"); target.setSubjectId("100"); target.setTitle("Example");
        try(var http=mockStatic(UpgradeHttp.class,CALLS_REAL_METHODS)) {
            http.when(()->UpgradeHttp.get(anyString(),anyMap())).thenReturn(JsonParser.parseString("{\"resources\":[{\"id\":1,\"title\":\"[SweetSub&LoliHouse] Example - 01 [1080p][CHS][MKV]\",\"fansub\":{\"name\":\"LoliHouse\"}}]}").getAsJsonObject());
            assertFalse(provider.scanStep(target));
            assertTrue(provider.scanStep(target));
            http.verify(()->UpgradeHttp.get("https://api.animes.garden/resources?pageSize=100&duplicate=false&page=1&include=Example",Map.of()));
            Release release=repository.all("upgrade_releases","joint",null,Release.class).get(0);
            assertEquals(Set.of("SweetSub","LoliHouse"),release.getGroups());
        }
    }
    @Test void malformedUnrelatedMikanNavigationCannotBlockValidSubjectAndRssBinding() {
        ConfigUtil.CONFIG.setMikanHost("https://mikanani.me");
        String html="<div class='bangumi-info'><a href='https://bgm.tv/subject/100'>Bangumi</a></div>"
                +"<a href='/Home/Bangumi/System.Collections.Generic.List`1[BangumiOpenApi.Model.ValueAnyOfInner]'>navigation</a>"
                +"<a href='/RSS/Bangumi?bangumiId=1'>RSS</a>";
        var result=MikanQuarterCatalog.binding(html,"https://mikanani.me/Home/Bangumi/1");
        assertEquals("100",result.subjectId());
        assertEquals(List.of("https://mikanani.me/RSS/Bangumi?bangumiId=1"),result.feeds());
    }
    @TempDir Path directory;
    private String prior; private Config original;
    @BeforeEach void before() {
        prior=System.getProperty("CONFIG"); System.setProperty("CONFIG",directory.resolve("config").toString()); DatabaseManager.close(); original=ConfigUtil.snapshot();
        var settings=new UpgradeSettings(); settings.setLibraryIds(List.of("library")); ConfigUtil.CONFIG.setUpgrade(settings);
    }
    @AfterEach void after() { DatabaseManager.close(); BeanUtil.copyProperties(original,ConfigUtil.CONFIG); if(prior==null) System.clearProperty("CONFIG"); else System.setProperty("CONFIG",prior); }
    @Test void gardenContinuesBeyondTwoHundredAndMergesSourcesWithoutEpisodeDedup() {
        var repository=new UpgradeRepository(); var provider=new ReleaseProvider(repository,new ReleaseAnalysisService());
        Target target=new Target(); target.setId("t"); target.setSubjectId("100"); target.setTitle("Example");
        try(var http=mockStatic(UpgradeHttp.class,CALLS_REAL_METHODS)) {
            http.when(()->UpgradeHttp.get(anyString(),anyMap())).thenAnswer(inv->{
                String url=inv.getArgument(0);
                if(url.contains("&include=Example")) return JsonParser.parseString("{\"resources\":[]}").getAsJsonObject();
                int page=Integer.parseInt(url.replaceAll(".*[?&]page=(\\d+).*","$1"));
                JsonArray items=new JsonArray(); int count=page<3?100:37;
                for(int i=0;i<count;i++) { int n=(page-1)*100+i; JsonObject item=new JsonObject(); item.addProperty("id",n); item.addProperty("title","[Group] Example - 01 [1080p][CHS][MKV]"); item.addProperty("infoHash",String.format("%040x",n+1)); item.addProperty("magnet","magnet:?xt=urn:btih:"+String.format("%040x",n+1)); items.add(item); }
                JsonObject result=new JsonObject(); result.add("resources",items); return result;
            });
            assertFalse(provider.scanStep(target)); assertFalse(provider.scanStep(target)); assertFalse(provider.scanStep(target));
            http.when(()->UpgradeHttp.execute(any(),anyMap(),any())).thenReturn(JsonParser.parseString("{\"resources\":[]}").getAsJsonObject());
            assertTrue(provider.scanStep(target));
            assertEquals(237,repository.all("upgrade_releases","t",null,Release.class).size());
            Release duplicate=new ReleaseAnalysisService().parse("[Group] Example - 01 [1080p][CHS][MKV]","100","RSS"); duplicate.setInfoHash(String.format("%040x",1)); duplicate.setTargetId("t"); duplicate.setSourceId("feed:1"); provider.accept(duplicate);
            assertEquals(237,repository.all("upgrade_releases","t",null,Release.class).size()); assertEquals(238,repository.all("upgrade_release_sources",null,null,Map.class).size());
        }
    }
    @Test void gardenExplicitContinuationOverridesAShortPageAndEmptyIncompleteIsAnError() {
        var repository=new UpgradeRepository(); var provider=new ReleaseProvider(repository,new ReleaseAnalysisService());
        Target target=new Target(); target.setId("t"); target.setSubjectId("100"); target.setTitle("Example");
        try(var http=mockStatic(UpgradeHttp.class,CALLS_REAL_METHODS)) {
            http.when(()->UpgradeHttp.get(anyString(),anyMap())).thenReturn(JsonParser.parseString("{\"resources\":[{\"id\":1,\"title\":\"Example - 01\"}],\"pagination\":{\"complete\":false}}").getAsJsonObject());
            assertFalse(provider.scanStep(target)); assertEquals(1,repository.get("upgrade_scan_cursors","garden:t",Cursor.class).orElseThrow().getOffset());
            http.when(()->UpgradeHttp.get(anyString(),anyMap())).thenReturn(JsonParser.parseString("{\"resources\":[],\"pagination\":{\"complete\":false}}").getAsJsonObject());
            assertThrows(UpgradeHttp.SourceFailure.class,()->provider.scanStep(target));
            assertEquals(1,repository.get("upgrade_scan_cursors","garden:t",Cursor.class).orElseThrow().getOffset());
        }
    }
    @Test void gardenDetailsSupplyFileCoverageWithoutExposingDirectoryPathsOrExecutingLinks() {
        var repository=new UpgradeRepository(); var provider=new ReleaseProvider(repository,new ReleaseAnalysisService());
        Release release=new ReleaseAnalysisService().parse("Example Complete","100","ANIMEGARDEN"); release.setTargetId("t"); release.setProvider("dmhy"); release.setProviderId("123"); provider.accept(release);
        try(var http=mockStatic(UpgradeHttp.class,CALLS_REAL_METHODS)) {
            http.when(()->UpgradeHttp.get("https://api.animes.garden/detail/dmhy/123",Map.of())).thenReturn(JsonParser.parseString("{\"description\":\"<b>CHS 外挂字幕</b>\",\"files\":[{\"name\":\"folder/Example - 01.mkv\"},{\"name\":\"folder/Example - 02.mkv\"},{\"name\":\"folder/NCOP.mkv\"}]}").getAsJsonObject());
            provider.enrich(release); assertEquals(Set.of("1","2"),release.getEpisodes()); assertTrue(release.getDetailAt()>0);
            assertFalse(release.getAnalysisContext().contains("folder/")); assertTrue(release.getAnalysisContext().contains("CHS 外挂字幕"));
            assertEquals(3,release.getFiles().size());
        }
    }
    @Test void retentionPreservesActiveVersionAndUnfinishedCommitEvidence() {
        var repository=new UpgradeRepository(); repository.event("obsolete","OLD","old decision"); repository.event("active-target","ACTIVE","active version evidence"); repository.event("unfinished","INSTALL","unfinished commit evidence");
        Version version=new Version(); version.setId("version"); version.setTargetId("active-target"); repository.save("upgrade_versions","version","active-target",null,"ACTIVE",1,version);
        Job job=new Job(); job.setId("unfinished"); job.setState(JobState.CLEANUP_PENDING); repository.save("upgrade_jobs","unfinished","other",null,"CLEANUP_PENDING",1,job);
        DatabaseManager.withConnection(c->{ try(var statement=c.prepareStatement("UPDATE upgrade_events SET updated_at=1")) { statement.executeUpdate(); return null; } });
        assertEquals(1,repository.pruneExpiredEvents(System.currentTimeMillis())); assertTrue(repository.all("upgrade_events","obsolete",null,Map.class).isEmpty());
        assertEquals(1,repository.all("upgrade_events","active-target",null,Map.class).size()); assertEquals(1,repository.all("upgrade_events","unfinished",null,Map.class).size());
    }
    @Test void aiCacheExpiresAndCoverageKeepsPausedTargetsInItsDenominator() {
        var repository=new UpgradeRepository();
        repository.save("upgrade_ai_cache","cached","model","cached","CACHED",1,Map.of("items",List.of()));
        assertTrue(repository.get("upgrade_ai_cache","cached",JsonObject.class).isPresent());
        DatabaseManager.withConnection(c->{ try(var statement=c.prepareStatement("UPDATE upgrade_ai_cache SET updated_at=1 WHERE id='cached'")) { statement.executeUpdate(); return null; } });
        assertTrue(repository.get("upgrade_ai_cache","cached",JsonObject.class).isEmpty());
        Target active=new Target(); active.setId("active"); active.setSubjectId("100"); active.setLibraryId("lib"); repository.save("upgrade_targets","active","lib","100:lib","MONITORING",1,active);
        Target paused=new Target(); paused.setId("paused"); paused.setSubjectId("101"); paused.setLibraryId("lib"); paused.setExcluded(true); repository.save("upgrade_targets","paused","lib","101:lib","PAUSED",1,paused);
        Release release=new Release(); release.setTargetId("active"); release.setState("WAITING_AI"); release.setReason("AI_DAILY_BUDGET_EXHAUSTED"); repository.save("upgrade_releases","release","active",null,"WAITING_AI",1,release);
        assertEquals(2,repository.coverageMetrics().get("totalTargets")); assertEquals(1,repository.coverageMetrics().get("discoveredResources")); assertEquals(1,repository.coverageMetrics().get("aiBudgetBlocked"));
    }
    @Test void provisionalResourceGainsHashWithoutDuplicatingAndFailureStatusSurvivesSave() {
        var repository=new UpgradeRepository(); var provider=new ReleaseProvider(repository,new ReleaseAnalysisService());
        Release first=new ReleaseAnalysisService().parse("[A] Example - 01 [1080p][CHS]","100","RSS"); first.setTargetId("t"); first.setSourceId("guid-1");
        String id=provider.accept(first).getId();
        Release resolved=new ReleaseAnalysisService().parse(first.getTitle(),"100","RSS"); resolved.setTargetId("t"); resolved.setSourceId("guid-1"); resolved.setInfoHash("a".repeat(40));
        Release canonical=provider.accept(resolved); assertEquals(id,canonical.getId());
        canonical.setState("UNAVAILABLE"); canonical.setRetryAt(123456789); provider.accept(canonical);
        assertEquals(1,repository.all("upgrade_releases","t",null,Release.class).size());
        assertEquals("UNAVAILABLE",repository.get("upgrade_releases",id,Release.class).orElseThrow().getState());
        assertEquals(123456789,repository.get("upgrade_releases",id,Release.class).orElseThrow().getRetryAt());
    }
    @Test void mikanFeedsAreReusedBetweenDailyDiscoveryPasses() {
        var repository=new UpgradeRepository(); var provider=new ReleaseProvider(repository,new ReleaseAnalysisService());
        Target target=new Target(); target.setId("t"); target.setSubjectId("100"); target.setTitle("Example");
        Cursor cursor=new Cursor(); cursor.setId("mikan:t"); cursor.setLastSuccess(System.currentTimeMillis()); cursor.getDiscoveredFeeds().add("https://mikan.example/rss/100");
        repository.save("upgrade_scan_cursors",cursor.getId(),target.getId(),null,"COMPLETE",1,cursor);
        try(var feeds=mockStatic(ani.rss.util.other.ItemsUtil.class)) {
            feeds.when(()->ani.rss.util.other.ItemsUtil.getItemsRaw("https://mikan.example/rss/100")).thenReturn(List.of(new ani.rss.util.other.ItemsUtil.RawRelease("id","[A] Example - 01 [1080p][CHS]","magnet:?xt=urn:btih:"+"b".repeat(40))));
            provider.rss(target); assertEquals(1,repository.all("upgrade_releases","t",null,Release.class).size());
        }
    }
    @Test void catalogSplitsMonthlyWindowAndDoesNotInventIncompletePremiere() {
        var repository=new UpgradeRepository(); Campaign campaign=new Campaign(); campaign.setId("c"); campaign.setStartDate("2024-01-01"); campaign.setEndDate("2024-01-31"); campaign.setLibraryId("library");
        var provider=new SubjectCatalogProvider(repository);
        try(var http=mockStatic(UpgradeHttp.class,CALLS_REAL_METHODS)) {
            http.when(()->UpgradeHttp.post(anyString(),anyMap(),any())).thenReturn(JsonParser.parseString("{\"total\":1000,\"data\":[]}").getAsJsonObject());
            assertFalse(provider.scanStep(campaign)); assertTrue(repository.get("upgrade_scan_cursors","catalog:c",Cursor.class).orElseThrow().isDaily());
            http.when(()->UpgradeHttp.post(anyString(),anyMap(),any())).thenReturn(JsonParser.parseString("{\"total\":1,\"data\":[{\"id\":1,\"name\":\"unknown date\",\"date\":\"\"}]}").getAsJsonObject());
            assertFalse(provider.scanStep(campaign)); Target target=repository.all("upgrade_targets",null,null,Target.class).get(0);
            assertNull(target.getPremiereDate()); assertEquals("WAITING_PREMIERE_EVIDENCE",target.getState());
        }
    }
    @Test void failedEmbyPagePreservesLastCompleteBatchAndDoesNotGrantFirstDownloadFreshness() {
        var settings=new UpgradeSettings(); settings.setEmbyUrl("http://emby.test"); settings.setEmbyApiKey("test-only"); settings.setLibraryIds(List.of("library")); ConfigUtil.CONFIG.setUpgrade(settings);
        var repository=new UpgradeRepository(); var emby=new EmbyLibraryIndexService(repository,new LibraryPathMappingService(),new ReleaseAnalysisService());
        try(var http=mockStatic(UpgradeHttp.class,CALLS_REAL_METHODS)) {
            http.when(()->UpgradeHttp.get(anyString(),anyMap())).thenReturn(JsonParser.parseString("{\"TotalRecordCount\":1,\"Items\":[{\"Id\":\"old\",\"Type\":\"Movie\"}]}").getAsJsonObject());
            assertTrue(emby.scanStep("library")); String batch=repository.get("upgrade_scan_cursors","emby:library",Cursor.class).orElseThrow().getCompletedBatch();
            http.when(()->UpgradeHttp.get(anyString(),anyMap())).thenThrow(new UpgradeHttp.SourceFailure("UPSTREAM_HTTP_500",true));
            assertThrows(UpgradeHttp.SourceFailure.class,()->emby.scanStep("library"));
            assertEquals(batch,repository.get("upgrade_scan_cursors","emby:library",Cursor.class).orElseThrow().getCompletedBatch());
            assertTrue(repository.get("emby_library_items",batch+":old",JsonObject.class).isPresent());
        }
    }
    @Test void metadataIsMissingOnlyLockedAndProviderConflictsArePreserved() throws Exception {
        Target target=new Target(); target.setId("t"); target.setSubjectId("100"); target.setTitle("official title"); target.setSummary("official summary"); target.setType("TV");
        Path nfo=directory.resolve("tvshow.nfo"); Files.writeString(nfo,"<tvshow><title>User title</title><lockedfields>plot</lockedfields></tvshow>");
        var fields=MetadataEnrichmentService.supplementNfo(nfo,target,"operation");
        String text=Files.readString(nfo); assertTrue(text.contains("User title")); assertFalse(text.contains("official title")); assertFalse(text.contains("official summary")); assertTrue(fields.contains("bangumi"));
        Files.writeString(nfo,"<tvshow><lockdata>true</lockdata><title>Locked</title></tvshow>"); assertTrue(MetadataEnrichmentService.supplementNfo(nfo,target,"operation2").isEmpty());
        Files.writeString(nfo,"<tvshow><uniqueid type=\"bangumi\">999</uniqueid></tvshow>"); assertThrows(java.io.IOException.class,()->MetadataEnrichmentService.supplementNfo(nfo,target,"operation3"));
    }
    @Test void realFfprobeAndThreeDecodeSamplesValidateSmallFixture() throws Exception {
        var verifier=new MediaVerificationService(); Assumptions.assumeTrue(verifier.available("ffmpeg")&&verifier.available("ffprobe"));
        Path video=directory.resolve("fixture-01.mkv");
        MediaVerificationService.run(List.of("ffmpeg","-v","error","-nostdin","-f","lavfi","-i","color=c=black:s=1280x720:r=5","-t","6","-c:v","libx264","-threads","1",video.toString()),30,100000);
        Release declared=new ReleaseAnalysisService().parse("[A] Example - 01 [720p][CHS]","100","TEST");
        var verified=verifier.verify(video,declared,new UpgradeSettings()); assertEquals(720,verified.attributes().getResolution()); assertEquals("mkv",verified.attributes().getContainer()); assertEquals(64,verified.sha256().length());
    }
    @Test void actualJapaneseSoftSubtitleCannotRetainAFalseChineseDeclarationOrOverrideHardSubEvidence() throws Exception {
        var verifier=new MediaVerificationService(); Assumptions.assumeTrue(verifier.available("ffmpeg")&&verifier.available("ffprobe"));
        Path subtitle=Files.writeString(directory.resolve("japanese.srt"),"1\n00:00:00,000 --> 00:00:05,000\nこれは日本語の字幕です。新しい物語が始まります。\n");
        Path video=directory.resolve("japanese-01.mkv");
        MediaVerificationService.run(List.of("ffmpeg","-v","error","-nostdin","-f","lavfi","-i","color=c=black:s=1280x720:r=5","-i",subtitle.toString(),"-t","6","-map","0:v","-map","1:s","-c:v","libx264","-threads","1","-c:s","srt","-metadata:s:s:0","language=jpn",video.toString()),30,100000);
        Release declared=new ReleaseAnalysisService().parse("[A] Example - 01 [720p][CHS][内封]","100","TEST");
        var actual=verifier.verify(video,declared,new UpgradeSettings()).attributes();
        assertEquals(Set.of("JPN"),actual.getLanguages()); assertEquals(QualityPolicyEngine.Verdict.REJECTED,new QualityPolicyEngine().evaluate(new QualityPolicyEngine.Policy(),actual,null).verdict());
        assertTrue(actual.getEvidence().stream().anyMatch(e->"subtitleDeclarationConflict".equals(e.getField())));
        declared.setSubtitlePackaging("HARD"); actual=verifier.verify(video,declared,new UpgradeSettings()).attributes();
        assertEquals(Set.of("CHS","JPN"),actual.getLanguages());
    }
    @Test void readableEmbeddedChineseTextCorrectsAWrongJapaneseLanguageTag() throws Exception {
        var verifier=new MediaVerificationService(); Assumptions.assumeTrue(verifier.available("ffmpeg")&&verifier.available("ffprobe"));
        Path subtitle=Files.writeString(directory.resolve("chinese.srt"),"1\n00:00:00,000 --> 00:00:05,000\n这是我们说过的话，书和车都已经进来了。\n");
        Path video=directory.resolve("chinese-01.mkv");
        MediaVerificationService.run(List.of("ffmpeg","-v","error","-nostdin","-f","lavfi","-i","color=c=black:s=1280x720:r=5","-i",subtitle.toString(),"-t","6","-map","0:v","-map","1:s","-c:v","libx264","-threads","1","-c:s","srt","-metadata:s:s:0","language=jpn",video.toString()),30,100000);
        Release declared=new ReleaseAnalysisService().parse("[A] Example - 01 [720p][简日][内封]","100","TEST");
        Release actual=verifier.verify(video,declared,new UpgradeSettings()).attributes(); assertEquals(Set.of("CHS"),actual.getLanguages());
        var policy=new QualityPolicyEngine.Policy(); policy.setRequiredLanguages(Set.of("JPN"));
        assertEquals(QualityPolicyEngine.Verdict.REJECTED,new QualityPolicyEngine().evaluate(policy,actual,null).verdict());
    }
    @Test void completionRetainsIndependentIdentityAndManifestWithoutInventingPremiere() throws Exception {
        Path before=Files.createDirectory(directory.resolve("before")),after=Files.createDirectory(directory.resolve("after"));
        var subscription=new ani.rss.entity.Ani(); subscription.setId("completed"); subscription.setBgmUrl("https://bgm.tv/subject/100"); subscription.setTitle("Example"); subscription.setUrl("https://rss.example/feed");
        UpgradeFileCoordinator.migrated(subscription,before.toString(),after.toString());
        var repository=new UpgradeRepository(); Target saved=repository.identity("upgrade_targets","100:UNASSIGNED",Target.class).orElseThrow();
        assertEquals("WAITING_LIBRARY",saved.getState()); assertEquals(after.toString(),saved.getOutputDirectory()); assertNull(saved.getPremiereDate()); assertTrue(saved.isFinished());
        JsonObject archive=repository.get("upgrade_events","completion-archive:completed",JsonObject.class).orElseThrow(); assertTrue(archive.has("files")); assertFalse(archive.get("premiereVerified").getAsBoolean());
    }
    @Test void existingNfoProvidesBoundedGroupsAndCannotReadExternalEntities() throws Exception {
        Path video=Files.writeString(directory.resolve("episode.mkv"),"fixture"); Path nfo=directory.resolve("episode.nfo");
        Files.writeString(nfo,"<episodedetails><uniqueid type=\"bangumi\">100</uniqueid><releasegroup>A &amp; B</releasegroup><subtitle>CHS</subtitle></episodedetails>");
        var evidence=ExistingMetadataEvidence.read(video,directory,false); assertEquals("100",evidence.bangumiId()); assertEquals(Set.of("A","B"),evidence.groups()); assertTrue(evidence.text().contains("CHS"));
        Files.writeString(nfo,"<!DOCTYPE x [<!ENTITY remote SYSTEM 'file:///missing-secret'>]><episodedetails><releasegroup>&remote;</releasegroup></episodedetails>");
        assertThrows(java.io.IOException.class,()->ExistingMetadataEvidence.read(video,directory,false));
    }
}
