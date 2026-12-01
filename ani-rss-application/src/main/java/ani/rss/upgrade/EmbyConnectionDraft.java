package ani.rss.upgrade;

import ani.rss.upgrade.UpgradeSettings.PathMapping;
import java.net.URI;
import java.util.List;
import java.util.Objects;

/** Credentials are only used for the current request. */
public record EmbyConnectionDraft(String embyUrl, String embyApiKey, List<String> libraryIds, List<PathMapping> embyMappings) {
    public EmbyConnectionDraft {
        libraryIds = libraryIds == null ? null : List.copyOf(libraryIds);
        embyMappings = embyMappings == null ? null : List.copyOf(embyMappings);
    }

    UpgradeSettings applyTo(UpgradeSettings saved) {
        String url = UpgradeHttp.base(Objects.toString(embyUrl,Objects.toString(saved.getEmbyUrl(),"")).strip());
        String key = Objects.toString(embyApiKey,"").strip();
        if (key.isEmpty() && !UpgradeSettings.blank(saved.getEmbyUrl()) && sameOrigin(url,saved.getEmbyUrl()))
            key = saved.getEmbyApiKey();
        saved.setEmbyUrl(url);
        saved.setEmbyApiKey(key);
        if (libraryIds!=null) saved.setLibraryIds(libraryIds);
        if (embyMappings!=null) saved.setEmbyMappings(embyMappings);
        return saved;
    }

    private static boolean sameOrigin(String first, String second) {
        URI a = URI.create(first), b = URI.create(second.strip());
        return a.getScheme().equalsIgnoreCase(Objects.toString(b.getScheme(),""))
                && a.getHost().equalsIgnoreCase(Objects.toString(b.getHost(),"")) && port(a)==port(b);
    }

    private static int port(URI uri) {
        return uri.getPort()>=0 ? uri.getPort() : "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    @Override public String toString() { return "EmbyConnectionDraft"; }
}
