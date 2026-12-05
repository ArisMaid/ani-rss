package ani.rss.upgrade;

import lombok.Data;
import java.util.ArrayList;
import java.util.List;

@Data
public class UpgradeSettings implements java.io.Serializable {
    private static final long serialVersionUID = 1L;
    public static final String LOCAL_LIBRARY_ID = "LOCAL";
    private String mediaSourceMode = LOCAL_LIBRARY_ID;
    private boolean autoCleanStaging = true;
    private String defaultPolicyId;
    private boolean defaultPolicyInitialized = false;
    private boolean notifications;
    private String embyUrl = "";
    private String embyApiKey = "";
    private boolean embyKeyConfigured;
    private boolean clearEmbyKey;
    private List<String> libraryIds = new ArrayList<>();
    private List<PathMapping> embyMappings = new ArrayList<>();
    private List<PathMapping> downloaderMappings = new ArrayList<>();
    private String tvRoot = "";
    private String movieRoot = "";
    private String stagingRoot = "";
    private String ffprobe = "ffprobe";
    private String ffmpeg = "ffmpeg";
    private String aiBaseUrl = "https://api.deepseek.com";
    private String aiApiKey = "";
    private boolean aiKeyConfigured;
    private boolean clearAiKey;
    private String aiModel = "";
    private boolean aiEnabled;
    private String aiTestFingerprint = "";
    private int aiDailyRequests = 500;
    private long aiDailyTokens = 1_000_000;
    private int aiConcurrency = 2;
    private int downloadConcurrency = 2;
    private long reserveBytes = 2L * 1024 * 1024 * 1024;
    private int noProgressHours = 6;
    private int downloadTimeoutHours = 72;
    private String timezone = "Asia/Shanghai";
    static boolean blank(String value) { return value == null || value.isBlank(); }

    public boolean hasLocalRoots() { return !blank(tvRoot) || !blank(movieRoot); }

    public boolean isEmbyConfigured() { return !blank(embyUrl) && !blank(embyApiKey) && !libraryIds.isEmpty(); }

    public boolean hasLibrary(String libraryId) {
        if (LOCAL_LIBRARY_ID.equals(libraryId)) return hasLocalRoots();
        return !UpgradeCampaignService.monitorOnly(libraryId) && libraryIds.contains(libraryId);
    }

    public record PathMapping(String remoteRoot, String localRoot) implements java.io.Serializable {}
}
