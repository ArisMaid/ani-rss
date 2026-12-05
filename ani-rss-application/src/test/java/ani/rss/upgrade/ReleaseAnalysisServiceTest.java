package ani.rss.upgrade;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ReleaseAnalysisServiceTest {
    private final ReleaseAnalysisService parser=new ReleaseAnalysisService();
    private final QualityPolicyEngine engine=new QualityPolicyEngine();

    private UpgradeModels.Release parse(String title) {
        return parser.parse(title,"100","FIXTURE");
    }

    @Test void recognizesBahamutAndGenericChinesePackaging() {
        var policy=new QualityPolicyEngine.Policy();
        for(String tag:List.of("Baha","Bahamut","巴哈","巴哈姆特")) {
            var release=parse("[ANi]["+tag+"] Example [01][1080p][MKV]");
            assertEquals(Set.of("ANi"),release.getGroups());
            assertEquals(Set.of("CHT"),release.getLanguages());
            assertEquals(QualityPolicyEngine.Verdict.UPGRADE,engine.evaluate(policy,release,null).verdict());
        }
        for(String tag:List.of("中字","中文","中文字幕")) {
            var release=parse("Example [01][1080p]["+tag+"][MKV]");
            assertEquals(Set.of("ZHO"),release.getLanguages());
            assertEquals(QualityPolicyEngine.Verdict.UPGRADE,engine.evaluate(policy,release,null).verdict());
        }
        Map.of("内嵌中字","HARD","内封中字","SOFT","外挂中字","EXTERNAL").forEach((tag,packaging)->{
            var release=parse("Example [01]["+tag+"]");
            assertEquals(Set.of("ZHO"),release.getLanguages());
            assertEquals(packaging,release.getSubtitlePackaging());
        });
    }

    @Test void skipsAnnouncementTagsAndMetadataNumbers() {
        var release=parse("[4月新番] [WEB][ANi][第2季][2026][10bit][8bit] Example [03v2][1080p]");
        assertEquals(Set.of("ANi"),release.getGroups());
        assertEquals(Set.of("3"),release.getEpisodes());
        assertEquals(2,release.getSeason());
        assertEquals(2,release.getCorrection());
        assertEquals(Set.of("ANi"),parse("[10月新番][完结][TV][ANi] Example [04]").getGroups());
    }

    @Test void recognizesUnderscoredLanguagesWithoutConfusingDualScriptsWithBilingualLayout() {
        for(String tag:List.of("CHS_JPN","SC_JP","CHS&JPN","JAP/GB","簡日")) {
            var r=parse("Example [01]["+tag+"]");
            assertEquals(Set.of("CHS","JPN"),r.getLanguages(),tag);
            assertEquals("BILINGUAL",r.getSubtitleLayout(),tag);
        }
        assertEquals(Set.of("CHT"),parse("Example [01][BIG5_MP4]").getLanguages());
        var dualScript=parse("Example [01][CHS-CHT]");
        assertEquals(Set.of("CHS","CHT"),dualScript.getLanguages());
        assertNull(dualScript.getSubtitleLayout());
        assertNull(parse("Example [01][CHS][JPN]").getSubtitleLayout());
        assertTrue(parse("Example [01][xCHS123]").getLanguages().isEmpty());
    }

    @Test void skipsNonGroupTagsAndNormalizesTechnicalAttributes() {
        var r=parse("[2026][新番][Bahamut][WEB-DL][1080p][CHS_JPN][简繁][桜都字幕组] Example [04][SoftSub_ASS_HEVC_Main10_HDR10+_E-AC-3][MKV]");
        assertEquals(Set.of("桜都字幕组"),r.getGroups());
        assertEquals("WEB",r.getSourceType());
        assertEquals("ASS",r.getSubtitleFormat());
        assertEquals("HEVC",r.getCodec());
        assertEquals("10BIT",r.getBitDepth());
        assertEquals("HDR10+",r.getHdr());
        assertEquals("AC3",r.getAudioCodec());
        Map.of("Tokyo-MX","TV","Netflix","WEB","DVD","DVD","BDMV","BD","Remux","BD","B-Global","WEB")
                .forEach((tag,source)->assertEquals(source,parse("Example [01]["+tag+"]").getSourceType(),tag));
        assertEquals("DV",parse("Example [Dolby_Vision HDR10+]").getHdr());
        assertEquals("SRT",parse("Example [VTT]").getSubtitleFormat());
        assertEquals("PGS",parse("Example [SUP]").getSubtitleFormat());
    }

    @Test void prefersRankedEvidenceToUnknownAndComparesPastTwoUnknowns() {
        var policy=new QualityPolicyEngine.Policy();
        policy.setGroups(List.of("ANi"));
        var bd=parse("[ANi] Example [01][中字][BD][1080p][MKV]");
        var unknown=parse("Example [01][中字][2160p][MKV]");
        assertEquals("GROUP",engine.evaluate(policy,bd,unknown).decisiveField());
        assertEquals("KNOWN_BETTER_THAN_UNKNOWN",engine.evaluate(policy,bd,unknown).reasonCode());
        bd.getGroups().clear();
        var decision=engine.evaluate(policy,bd,unknown);
        assertEquals("SOURCE",decision.decisiveField());
        assertEquals("KNOWN_BETTER_THAN_UNKNOWN",decision.reasonCode());
        assertTrue(decision.explanation().stream().anyMatch(line->line.startsWith("GROUP 双方未知")));
        assertEquals("CANDIDATE_UNKNOWN_LOWER",engine.evaluate(policy,unknown,bd).reasonCode());
        var web=parse("Example [01][中字][WEB][2160p][MKV]");
        assertEquals("SOURCE",engine.evaluate(policy,bd,web).decisiveField());
    }

    @Test void aiAcceptsExactUnusualEvidenceAndRejectsAudioAndInvalidValues() {
        var release=new UpgradeModels.Release();
        release.setId("r"); release.setTitle("Screen master: UHD display, second run, remastered, captions for Taiwan, picture sealed, AOM stream, opening chapter; [JAP Audio]");
        DeepSeekAnalysisClient.applyValidated(List.of(release),JsonParser.parseString("""
                {"items":[{"id":"r","fields":[
                  {"field":"resolution","quote":"UHD display","value":3072},
                  {"field":"season","quote":"second run","value":2},
                  {"field":"correction","quote":"remastered","value":3},
                  {"field":"episodes","quote":"opening chapter","value":["1"]},
                  {"field":"languages","quote":"captions for Taiwan","value":["CHT"]},
                  {"field":"languages","quote":"[JAP Audio]","value":["JPN"]},
                  {"field":"languages","quote":"remastered","value":["CHS","BAD"]},
                  {"field":"subtitleLayout","quote":"not present","value":"BILINGUAL"},
                  {"field":"subtitlePackaging","quote":"picture sealed","value":"HARD"},
                  {"field":"codec","quote":"AOM stream","value":"AV1"},
                  {"field":"correction","quote":"remastered","value":2.5}
                ]}]}
                """).getAsJsonObject());
        assertEquals(3072,release.getResolution());
        assertEquals(2,release.getSeason());
        assertEquals(3,release.getCorrection());
        assertEquals(Set.of("1"),release.getEpisodes());
        assertEquals(Set.of("CHT"),release.getLanguages());
        assertNull(release.getSubtitleLayout());
        assertEquals("HARD",release.getSubtitlePackaging());
        assertEquals("AV1",release.getCodec());
    }
}
