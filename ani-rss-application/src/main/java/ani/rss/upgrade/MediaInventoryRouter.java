package ani.rss.upgrade;

import ani.rss.upgrade.UpgradeModels.Target;
import ani.rss.upgrade.UpgradeModels.Version;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.util.List;

@Service
@Primary
public class MediaInventoryRouter implements MediaInventoryService {
    private final LocalLibraryIndexService local;
    private final EmbyLibraryIndexService emby;

    public MediaInventoryRouter(LocalLibraryIndexService local, EmbyLibraryIndexService emby) {
        this.local = local;
        this.emby = emby;
    }

    private MediaInventoryService inventory(String libraryId) {
        return UpgradeSettings.LOCAL_LIBRARY_ID.equals(libraryId) ? local : emby;
    }

    @Override public boolean isFresh(String libraryId) {
        return ani.rss.util.other.ConfigUtil.snapshot().getUpgrade().hasLibrary(libraryId) && inventory(libraryId).isFresh(libraryId);
    }
    @Override public boolean scanStep(String libraryId) { return inventory(libraryId).scanStep(libraryId); }
    @Override public List<Version> adopt(Target target) throws IOException { return inventory(target.getLibraryId()).adopt(target); }

    @Override public void validateAdopted(Version version) throws IOException {
        if ("LOCAL_ADOPTED".equals(version.getOrigin())) local.validateAdopted(version);
        if ("EMBY_ADOPTED".equals(version.getOrigin())) emby.validateAdopted(version);
    }
}
