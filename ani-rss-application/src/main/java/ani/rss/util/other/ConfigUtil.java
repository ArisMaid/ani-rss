package ani.rss.util.other;

import ani.rss.commons.FileUtils;
import ani.rss.commons.AtomicFileWriter;
import ani.rss.commons.GsonStatic;
import ani.rss.commons.URLUtils;
import ani.rss.entity.Config;
import ani.rss.entity.Login;
import ani.rss.entity.NotificationConfig;
import ani.rss.enums.AniSortTypeEnum;
import ani.rss.enums.BgmTokenTypeEnum;
import ani.rss.enums.OffsetTypeEnum;
import ani.rss.persistence.ConfigStore;
import ani.rss.util.basic.LogUtil;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.bean.DynaBean;
import cn.hutool.core.bean.copier.CopyOptions;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.lang.func.Func1;
import cn.hutool.core.lang.func.LambdaUtil;
import cn.hutool.core.text.StrFormatter;
import cn.hutool.core.util.StrUtil;
import cn.hutool.system.OsInfo;
import cn.hutool.system.SystemUtil;
import lombok.extern.slf4j.Slf4j;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Slf4j
public class ConfigUtil {
    private static final Object SYNC_LOCK = new Object();

    public static final Config CONFIG = new Config();
    public static final String FILE_NAME = "config.v2.json";
    private static final ConfigStore STORE = new ConfigStore(
            CONFIG,
            () -> getConfigFile().toPath(),
            ConfigUtil::format);

    /*
      默认配置
     */
    static {
        String rootPath = "/Media";

        OsInfo osInfo = SystemUtil.getOsInfo();
        if (osInfo.isMac() || osInfo.isWindows()) {
            rootPath = FileUtil.getUserHomePath() + "/Downloads";
        }

        String downloadPath = FileUtils.getAbsolutePath(new File(rootPath, "番剧"));
        String ovaDownloadPath = FileUtils.getAbsolutePath(new File(rootPath, "剧场版"));
        String completedPath = FileUtils.getAbsolutePath(new File(rootPath, "已完结番剧"));

        String downloadPathTemplate = StrFormatter.format("{}/${title}/Season ${season}", downloadPath);
        String ovaDownloadPathTemplate = StrFormatter.format("{}/${title}", ovaDownloadPath);
        String completedPathTemplate = StrFormatter.format("{}/${title}/Season ${season}", completedPath);

        String notificationTemplate = """
                ${emoji}${emoji}${emoji}
                事件类型: ${action}
                标题: ${title}
                评分: ${score}
                TMDB: ${tmdburl}
                TMDB标题: ${themoviedbName}
                BGM: ${bgmUrl}
                季: ${season}
                集: ${episode}
                字幕组: ${subgroup}
                进度: ${currentEpisodeNumber}/${totalEpisodeNumber}
                首播:  ${year}年${month}月${date}日
                事件: ${text}
                下载位置: ${downloadPath}
                TMDB集标题: ${episodeTitle}
                ${emoji}${emoji}${emoji}
                """;

        String downloadToolType = SystemUtil.get("DOWNLOAD_TOOL_TYPE", "qBittorrent");
        String downloadToolHost = SystemUtil.get("DOWNLOAD_TOOL_HOST", "");
        String downloadToolUsername = SystemUtil.get("DOWNLOAD_TOOL_USERNAME", "");
        String downloadToolPassword = SystemUtil.get("DOWNLOAD_TOOL_PASSWORD", "");

        String proxyList = """
                mikanani.me
                mikanime.tv
                anibt.net
                animes.garden
                nyaa.si
                acg.rip
                google.com
                tmdb.org
                themoviedb.org
                anilist.co
                wushuo.top
                bgm.tv
                bangumi.tv
                chii.in
                github.com
                raw.githubusercontent.com
                telegram.org
                """;

        CONFIG.setRssSleepMinutes(15)
                .setMikanHost("https://mikanani.me")
                .setTmdbApi("https://api.themoviedb.org")
                .setTmdbApiKey("")
                .setTmdbImage("https://image.tmdb.org")
                .setTmdbAnime(true)
                .setRenameSleepSeconds(10)
                .setRename(true)
                .setRss(true)
                .setRssTimeout(20)
                .setCustomTags(new ArrayList<>())
                .setDelayedDownload(0)
                .setFileExist(false)
                .setAwaitStalledUP(true)
                .setDelete(false)
                .setDeleteStandbyRSSOnly(false)
                .setOffset(false)
                .setOffsetType(OffsetTypeEnum.AUTO_OFFSET)
                .setTitleYear(true)
                .setAutoDisabled(false)
                .setDownloadPathTemplate(downloadPathTemplate)
                .setOvaDownloadPathTemplate(ovaDownloadPathTemplate)
                .setDownloadToolHost(downloadToolHost)
                .setDownloadToolType(downloadToolType)
                .setDownloadRetry(3)
                .setDownloadToolUsername(downloadToolUsername)
                .setDownloadToolPassword(downloadToolPassword)
                .setQbUseDownloadPath(false)
                .setQbContentLayout("Original")
                .setRatioLimit(-2)
                .setSeedingTimeLimit(-2)
                .setInactiveSeedingTimeLimit(-2)
                .setSkip5(true)
                .setStandbyRss(false)
                .setCoexist(false)
                .setLogsMax(128)
                .setDebug(false)
                .setProcrastinatingMasterOnly(true)
                .setProxy(false)
                .setProxyHost("")
                .setProxyPort(8080)
                .setProxyUsername("")
                .setProxyPassword("")
                .setDownloadCount(0)
                .setLogin(new Login()
                        .setUsername("")
                        .setPassword("")
                )
                .setMultiLoginForbidden(true)
                .setLoginEffectiveHours(3)
                .setExclude(List.of("720[Pp]", "\\d-\\d", "合集", "特别篇"))
                .setImportExclude(false)
                .setEnabledExclude(false)
                .setTmdb(true)
                .setBgmJpName(false)
                .setTmdbId(false)
                .setTmdbLanguage("zh-CN")
                .setTmdbRomaji(false)
                .setTmdbOriginalName(false)
                .setIpWhitelist(false)
                .setIpWhitelistStr("")
                .setOmit(true)
                .setMissingEpisodeRecoveryEnabled(true)
                .setBgmToken("")
                .setBgmTokenType(BgmTokenTypeEnum.INPUT)
                .setBgmAppID("")
                .setBgmAppSecret("")
                .setBgmRefreshToken("")
                .setBgmRedirectUri("")
                .setApiKey("")
                .setDownloadNew(false)
                .setInnerIP(false)
                .setRenameTemplate("[${subgroup}] ${title} S${seasonFormat}E${episodeFormat}")
                .setRenameDelYear(true)
                .setRenameDelTmdbId(true)
                .setPriorityKeywordsEnable(false)
                .setPriorityKeywords(new ArrayList<>())
                .setVerifyLoginIp(false)
                .setAutoTrackersUpdate(false)
                .setTrackersUpdateUrls("https://cf.trackerslist.com/best.txt")
                .setAutoUpdate(false)
                .setVersion("")
                .setBgmImageSize("medium")
                .setCustomCss("")
                .setCustomJs("")
                .setCustomEpisode(false)
                .setCustomEpisodeStr(RenameUtil.REG_STR)
                .setCustomEpisodeGroupIndex(2)
                .setProvider("115 Open")
                .setUpload(true)
                .setUpLimit(0L)
                .setDlLimit(0L)
                .setExpirationTime(0L)
                .setOutTradeNo("")
                .setTryOut(false)
                .setVerifyExpirationTime(false)
                .setProcrastinating(false)
                .setProcrastinatingDay(14)
                .setGithubToken("")
                .setUpdateTotalEpisodeNumber(false)
                .setForceUpdateTotalEpisodeNumber(false)
                .setOpenListDownloadTimeout(60)
                .setOpenListDownloadRetryNumber(5L)
                .setConfigBackup(false)
                .setConfigBackupDay(7)
                .setCompleted(false)
                .setCompletedPathTemplate(completedPathTemplate)
                .setNotificationTemplate(notificationTemplate)
                .setNotificationConfigList(new ArrayList<>())
                .setApiKey("")
                .setCopyMasterToStandby(false)
                .setSortType(AniSortTypeEnum.SCORE)
                .setTmdbIdPlexMode(false)
                .setProxyList(proxyList)
                .setScrape(false)
                .setFollowDay(14)
                .setBangumiIniEnabled(false)
                .setReplace(false)
                .setMaxFileNameLength(0)
                .setLimitLoginAttempts(true)
                .setReverseProxyTrustIpList(List.of("127.0.0.1"))
                .setReverseProxyTrustIpListEnabled(false)
                .setSubtitleIndependentFolderEnabled(false)
                .setSubtitleIndependentFolderName("Subs")
                .setBgmApi("https://api.bgm.tv")
                .setAutoStart(false)
                .setAllowCors(false)
                .setUuid(UUID.randomUUID().toString());
        STORE.markCommitted(CONFIG);
    }

    /**
     * 获取设置文件夹
     *
     * @return 文件夹
     */
    public static File getConfigDir() {
        String configDir = SystemUtil.get("CONFIG");
        if (StrUtil.isNotBlank(configDir)) {
            return new File(configDir);
        }

        // 若当前目录存在 config 则优先使用
        File file = new File("config").getAbsoluteFile();
        if (file.exists()) {
            return file;
        }

        // macOS / Windows 默认为 用户目录/ani-rss
        OsInfo osInfo = SystemUtil.getOsInfo();
        if (osInfo.isWindows() || osInfo.isMac()) {
            file = new File(FileUtil.getUserHomePath(), "ani-rss");
        }

        return file;
    }

    /**
     * 获取设置文件
     *
     * @return 设置文件
     */
    public static File getConfigFile() {
        File configDir = getConfigDir();
        return new File(configDir + File.separator + FILE_NAME);
    }

    /**
     * 加载设置
     */
    public static void load() {
        synchronized (SYNC_LOCK) {
            loadLocked();
        }
        TorrentUtil.loadDownloadTool();
    }

    private static void loadLocked() {
        STORE.load(STORE.snapshot());
        LogUtil.loadLogback();
        log.debug("加载配置文件 {}", STORE.path());
    }

    /**
     * 将设置保存到磁盘
     */
    public static void sync() {
        synchronized (SYNC_LOCK) {
            syncLocked();
        }
    }

    private static void syncLocked() {
        STORE.commitRuntimeCandidate();
        LogUtil.loadLogback();
    }

    public static void sync(Config config) {
        synchronized (SYNC_LOCK) {
            syncLocked(config);
        }
    }

    private static void syncLocked(Config config) {
        STORE.commit(config);
        LogUtil.loadLogback();
        log.debug("保存成功 {}", STORE.path());
    }

    public static Config copy(Config config) {
        return GsonStatic.fromJson(GsonStatic.toJson(config), Config.class);
    }

    public static Config snapshot() {
        return STORE.snapshot();
    }
    public static void syncExpected(Config config,long expectedRevision) {
        synchronized(SYNC_LOCK) {
            Config current=snapshot();
            if(current.getUpgradeModeRevision()!=expectedRevision) ani.rss.upgrade.UpgradeModeService.conflict(current.getUpgradeModeRevision());
            syncLocked(config);
        }
    }

    public static void markSavedAiConnectionTested(String fingerprint) {
        synchronized (SYNC_LOCK) {
            Config current = snapshot();
            var settings = current.getUpgrade();
            if (!ani.rss.upgrade.DeepSeekAnalysisClient.fingerprint(settings).equals(fingerprint))
                throw new IllegalArgumentException("AI 配置已在自检期间改变，请使用当前连接重新自检");
            if (!fingerprint.equals(settings.getAiTestFingerprint())) {
                settings.setAiTestFingerprint(fingerprint);
                syncLocked(current);
            }
        }
    }

    public static void finishDefaultUpgradePolicyInitialization(String defaultPolicyId) {
        synchronized (SYNC_LOCK) {
            Config candidate=snapshot();
            var settings=candidate.getUpgrade();
            if (settings.isDefaultPolicyInitialized()) return;
            if (defaultPolicyId!=null) settings.setDefaultPolicyId(defaultPolicyId);
            settings.setDefaultPolicyInitialized(true);
            STORE.commit(candidate);
        }
    }

    public static void switchUpgradeMode(ani.rss.upgrade.UpgradeMode mode, long expectedRevision) {
        synchronized (SYNC_LOCK) {
            Config candidate = snapshot();
            ani.rss.upgrade.UpgradeModeService.normalize(candidate);
            if (candidate.getUpgradeModeRevision() != expectedRevision)
                ani.rss.upgrade.UpgradeModeService.conflict(candidate.getUpgradeModeRevision());
            candidate.setUpgradeMode(mode);
            syncLocked(candidate);
        }
    }

    public static long revision() {
        return STORE.revision();
    }

    public static String downloadToolType() {
        return STORE.downloadToolType();
    }

    public static ConfigStore.SecurityConfiguration securityConfiguration() {
        return STORE.securityConfiguration();
    }

    public static Config validateCandidate(Config candidate) {
        return STORE.validateCandidate(candidate);
    }

    public static Config validateImportCandidate(Config candidate) {
        return STORE.validateOverlay(candidate, STORE.snapshot());
    }

    /**
     * 处理设置内的url与文件路径标准
     *
     * @param config 设置
     */
    public static void format(Config config) {
        if (config.getOffsetType() == null) {
            config.setOffsetType(OffsetTypeEnum.AUTO_OFFSET);
        }
        ani.rss.upgrade.UpgradeModeService.normalize(config);
        if (!List.of("Original", "Subfolder", "NoSubfolder").contains(config.getQbContentLayout())) {
            config.setQbContentLayout("Original");
        }
        formatPath(config);
        formatUrl(config);

        String messageTemplate = config.getNotificationTemplate();
        config.setNotificationTemplate(messageTemplate.trim());

        NotificationConfig newNotificationConfig = NotificationConfig.createNotificationConfig();

        List<NotificationConfig> notificationConfigList = config.getNotificationConfigList();

        CopyOptions copyOptions = CopyOptions
                .create()
                .setIgnoreNullValue(true)
                // 禁止覆盖模式 仅补全null值
                .setOverride(false);

        for (NotificationConfig notificationConfig : notificationConfigList) {
            BeanUtil.copyProperties(newNotificationConfig, notificationConfig, copyOptions);
        }
    }

    /**
     * 处理url
     *
     * @param config 设置
     */
    public static void formatUrl(Config config) {
        List<Func1<Config, String>> func1List = List.of(
                Config::getDownloadToolHost,
                Config::getMikanHost,
                Config::getTmdbApi
        );

        DynaBean dynaBean = DynaBean.create(config);

        for (Func1<Config, String> func1 : func1List) {
            String fieldName = LambdaUtil.getFieldName(func1);
            String v = func1.callWithRuntimeException(config);
            v = URLUtils.getUrlStr(v);
            dynaBean.set(fieldName, v);
        }
    }

    /**
     * 处理文件路径
     *
     * @param config 设置
     */
    public static void formatPath(Config config) {
        List<Func1<Config, String>> func1List = List.of(
                Config::getDownloadPathTemplate,
                Config::getOvaDownloadPathTemplate,
                Config::getCompletedPathTemplate
        );

        DynaBean dynaBean = DynaBean.create(config);

        for (Func1<Config, String> func1 : func1List) {
            String fieldName = LambdaUtil.getFieldName(func1);
            String v = func1.callWithRuntimeException(config);
            v = FileUtils.getAbsolutePath(v);
            dynaBean.set(fieldName, v);
        }
    }

}
