package ani.rss.upgrade;

import ani.rss.upgrade.UpgradeModels.Target;
import ani.rss.upgrade.UpgradeModels.Version;
import java.io.IOException;
import java.util.List;

public interface MediaInventoryService {
    boolean isFresh(String libraryId);
    boolean scanStep(String libraryId);
    List<Version> adopt(Target target) throws IOException;
    void validateAdopted(Version version) throws IOException;
}
