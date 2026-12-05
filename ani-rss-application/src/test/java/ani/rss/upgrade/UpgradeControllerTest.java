package ani.rss.upgrade;

import ani.rss.commons.GsonStatic;
import ani.rss.config.CustomExceptionHandler;
import ani.rss.controller.v2.UpgradeController;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.GsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class UpgradeControllerTest {
    private static final String SIMULATE="/api/v2/upgrade/policies/simulate";
    private final MockMvc mvc;

    UpgradeControllerTest() {
        var controller=new UpgradeController(null,null,null,new QualityPolicyEngine(),null,null,null,null,null,null,null);
        var gson=new GsonHttpMessageConverter();
        gson.setGson(GsonStatic.GSON);
        mvc=MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new CustomExceptionHandler())
                .setMessageConverters(new StringHttpMessageConverter(StandardCharsets.UTF_8),gson).build();
    }

    @Test void ranksOnlyUpgradesAndReturnsOriginalParsedMetadata() throws Exception {
        var p=new QualityPolicyEngine.Policy();
        p.setDimensions(List.of(QualityPolicyEngine.Dimension.RESOLUTION,QualityPolicyEngine.Dimension.CORRECTION));
        p.setExcludeKeywords(List.of("机翻"));
        var result=simulate(p,"[A] Title S02E05 [1080p][CHS][MKV]",List.of(
                "[B] Title S03E09 [2160p][CHS_JPN][SoftSub][ASS][WEB-DL][HEVC][Main10][AAC][MKV]",
                "[B] Title [2160p][CHS][MKV] v2",
                "[B] Title S01E01 [1080p][CHS][MKV]",
                "[B] Title S01E01 [2160p][CHS][MKV] 机翻"));
        assertEquals(1,result.get("winnerIndex").getAsInt());
        assertEquals(2,result.getAsJsonObject("existing").getAsJsonObject("parsed").get("season").getAsInt());
        var results=result.getAsJsonArray("results");
        var first=results.get(0).getAsJsonObject();
        assertEquals(2,first.get("rank").getAsInt());
        assertEquals("UPGRADE",first.get("verdict").getAsString());
        assertEquals("RESOLUTION",first.get("decisiveField").getAsString());
        var parsed=first.getAsJsonObject("parsed");
        assertEquals(3,parsed.get("season").getAsInt());
        assertEquals("9",parsed.getAsJsonArray("episodes").get(0).getAsString());
        assertEquals("ASS",parsed.get("subtitleFormat").getAsString());
        assertTrue(parsed.get("hdr").isJsonNull());
        var winner=results.get(1).getAsJsonObject();
        assertTrue(winner.get("episodeAssumed").getAsBoolean());
        assertTrue(winner.getAsJsonObject("parsed").getAsJsonArray("episodes").isEmpty());
        assertEquals(1,winner.get("rank").getAsInt());
        assertTrue(results.get(2).getAsJsonObject().get("rank").isJsonNull());
        assertEquals("REJECTED",results.get(3).getAsJsonObject().get("verdict").getAsString());
        assertTrue(results.get(3).getAsJsonObject().get("rank").isJsonNull());
    }

    @Test void simulatedAlignmentPreservesBatchRulesAndStableInputOrder() throws Exception {
        var p=new QualityPolicyEngine.Policy();
        p.setBatchPreference("PREFER_BATCH");
        String batch="Title S03E02-03 [1080p][CHS][MKV]", single="Title S02E01 [1080p][CHS][MKV]";
        var ranked=simulate(p,null,List.of(single,batch,batch));
        assertTrue(ranked.get("existing").isJsonNull());
        assertEquals(1,ranked.get("winnerIndex").getAsInt());
        assertEquals("FIRST_DOWNLOAD",ranked.getAsJsonArray("results").get(0).getAsJsonObject().get("reasonCode").getAsString());
        p.setBatchPreference("SINGLE_ONLY");
        var rejected=simulate(p,single,List.of(batch));
        assertEquals(-1,rejected.get("winnerIndex").getAsInt());
        assertEquals("REJECTED",rejected.getAsJsonArray("results").get(0).getAsJsonObject().get("verdict").getAsString());
    }

    @Test void rejectsInvalidSimulationRequests() throws Exception {
        for(String body:List.of(
                "{\"candidateTitles\":[\"Title\"]}",
                "{\"policy\":{},\"candidateTitles\":[]}",
                "{\"policy\":{},\"candidateTitles\":[null]}",
                "{\"policy\":{},\"candidateTitles\":[\"   \"]}",
                "{\"policy\":{},\"candidateTitles\":[\""+ "a".repeat(501)+"\"]}",
                "{\"policy\":{},\"existingTitle\":\""+ "a".repeat(501)+"\",\"candidateTitles\":[\"Title\"]}",
                "{\"policy\":{\"excludeKeywords\":[\"/[/\"]},\"candidateTitles\":[\"Title\"]}")) {
            mvc.perform(post(SIMULATE).contextPath("/api").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
    }

    private JsonObject simulate(QualityPolicyEngine.Policy policy,String existing,List<String> titles) throws Exception {
        var request=new UpgradeController.SimulationRequest(policy,existing,titles);
        String json=mvc.perform(post(SIMULATE).contextPath("/api").contentType(MediaType.APPLICATION_JSON)
                        .content(GsonStatic.toJson(request))).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return JsonParser.parseString(json).getAsJsonObject();
    }
}
