package ani.rss.download;

import ani.rss.entity.Ani;
import ani.rss.entity.Config;
import ani.rss.entity.NotificationConfig;
import ani.rss.entity.torrent.TorrentsInfo;
import ani.rss.entity.torrent.TransmissionTorrentsInfo;
import ani.rss.enums.NotificationStatusEnum;
import ani.rss.enums.NotificationTypeEnum;
import ani.rss.enums.TorrentsStateEnum;
import ani.rss.service.DownloadService;
import ani.rss.upgrade.UpgradeModels.*;
import ani.rss.upgrade.UpgradeNotificationService;
import ani.rss.upgrade.UpgradeRepository;
import ani.rss.upgrade.UpgradeSettings;
import ani.rss.util.other.ConfigUtil;
import cn.hutool.extra.spring.SpringUtil;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DownloaderAdapterRegressionTest {
    @Test void transmissionSeedingQueueIsFinishedEvenWhenIsFinishedIsFalse() {
        var torrent=new TransmissionTorrentsInfo.Torrent()
                .setStatus(5).setIsFinished(false).setDownloadDir("/staging").setHaveValid(10L).setTotalSize(10L);
        torrent.setId("5");
        var info=torrent.toTorrentsInfo();
        assertEquals(TorrentsStateEnum.queuedUP,info.getState());
        assertTrue(info.finished());
    }

    @Test void ariaDeletesStoppedResultsWithTheResultRpc() throws Exception {
        var requestBody=new AtomicReference<String>();
        HttpServer server=server(requestBody,"{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":\"OK\"}");
        try {
            var config=new Config().setProxy(false).setDownloadToolHost(url(server)).setDownloadToolPassword("test-only");
            var adapter=new Aria2(config);
            for(var state:List.of(TorrentsStateEnum.error,TorrentsStateEnum.missingFiles,TorrentsStateEnum.stoppedUP)) {
                assertTrue(adapter.delete(new TorrentsInfo().setId("gid").setState(state),false));
                assertEquals("aria2.removeDownloadResult",method(requestBody.get()));
            }
            assertTrue(adapter.delete(new TorrentsInfo().setId("gid").setState(TorrentsStateEnum.downloading),false));
            assertEquals("aria2.remove",method(requestBody.get()));
        } finally { server.stop(0); }
    }

    @Test void astrBotReceivesCompletionWhenPremiereIsMissingOrInvalid() throws Exception {
        var requestBody=new AtomicReference<String>();
        HttpServer server=server(requestBody,"{\"status\":\"ok\"}");
        try(var configSource=mockStatic(ConfigUtil.class,CALLS_REAL_METHODS);var beans=mockStatic(SpringUtil.class)) {
            var downloader=mock(DownloadService.class);
            when(downloader.getDownloadPath(any(Ani.class))).thenReturn(".");
            beans.when(()->SpringUtil.getBean(DownloadService.class)).thenReturn(downloader);
            Config config=new Config().setProxy(false).setUpgrade(new UpgradeSettings());
            config.getUpgrade().setNotifications(true);
            config.setNotificationConfigList(List.of(NotificationConfig.createNotificationConfig()
                    .setNotificationTemplate("${text}")
                    .setNotificationType(NotificationTypeEnum.ASTRBOT).setStatusList(List.of(NotificationStatusEnum.DOWNLOAD_END))
                    .setAstrBotHost(url(server)).setAstrBotApiKey("test-only").setAstrBotUmo("fixture").setAstrBotImage(false)));
            configSource.when(ConfigUtil::snapshot).thenReturn(config);
            var repository=mock(UpgradeRepository.class);
            var notifications=new UpgradeNotificationService(repository);
            var target=new Target(); target.setSubjectId("100"); target.setTitle("Fixture"); target.setOutputRoot(".");
            var job=new Job(); job.setId("job"); job.setState(JobState.COMPLETED); job.setMessage("新版已安装");
            for(String date:new String[]{null,"invalid-date"}) {
                target.setPremiereDate(date);
                requestBody.set(null);
                assertDoesNotThrow(()->notifications.completed(target,job));
                assertEquals("新版已安装",JsonParser.parseString(requestBody.get()).getAsJsonObject().get("message").getAsString());
                assertEquals(JobState.COMPLETED,job.getState());
            }
            verify(repository,times(2)).save(eq("upgrade_events"),eq("notification:job:ASTRBOT:10"),eq("job"),
                    eq("notification:job:ASTRBOT:10"),eq("NOTIFICATION_DISPATCHED"),eq(1L),any());
        } finally { server.stop(0); }
    }

    private static String method(String request) {
        return JsonParser.parseString(request).getAsJsonObject().get("method").getAsString();
    }
    private static String url(HttpServer server) { return "http://127.0.0.1:"+server.getAddress().getPort(); }
    private static HttpServer server(AtomicReference<String> received,String body) throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/",exchange->{
            received.set(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
            byte[] bytes=body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200,bytes.length);
            try(var output=exchange.getResponseBody()) { output.write(bytes); }
        });
        server.start();
        return server;
    }
}
