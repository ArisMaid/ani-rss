package ani.rss.upgrade;

import ani.rss.upgrade.UpgradeModels.*;
import ani.rss.exception.ApiProblemException;
import ani.rss.persistence.DatabaseManager;
import ani.rss.util.other.ConfigUtil;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import java.time.LocalDate;
import java.util.*;

@Service
public class UpgradeCampaignService {
    private static final String INITIAL_POLICY_ID="default:seasonal-balanced";
    private final UpgradeRepository repository;
    private final QualityPolicyEngine policies;
    private final MikanQuarterCatalog mikan;
    public UpgradeCampaignService(UpgradeRepository repository,QualityPolicyEngine policies) { this(repository,policies,null); }
    @org.springframework.beans.factory.annotation.Autowired
    public UpgradeCampaignService(UpgradeRepository repository,QualityPolicyEngine policies,MikanQuarterCatalog mikan) { this.repository=repository; this.policies=policies; this.mikan=mikan; }
    public List<ani.rss.entity.Mikan.Season> mikanSeasons() { return mikan.seasons(); }
    public String exclusionSubject(String mikanId) { return mikan.exclusionSubject(mikanId); }
    public List<MikanCatalogEntry> mikanPreview(int year,String season) { return mikan.preview(year,season); }
    public List<QualityPolicyEngine.Policy> listPolicies() {
        return repository.list("upgrade_policies",null,"ACTIVE",0,200,QualityPolicyEngine.Policy.class);
    }

    public synchronized void ensureDefaultPolicyInitialized() {
        var settings=ConfigUtil.snapshot().getUpgrade();
        if(settings.isDefaultPolicyInitialized()) return;
        var active=listPolicies();
        String defaultId=null;
        if(active.isEmpty()) {
            var policy=QualityPolicyPresets.catalog().presets().stream()
                    .filter(p->"seasonal-balanced".equals(p.id())).findFirst().orElseThrow().policy();
            // A stable ID lets a retry finish saving configuration if the DB write already succeeded.
            policy.setId(INITIAL_POLICY_ID);
            policies.validate(policy);
            repository.save("upgrade_policies",policy.getId(),null,null,"ACTIVE",policy.getRevision(),policy);
            defaultId=policy.getId();
        } else if(active.stream().anyMatch(p->INITIAL_POLICY_ID.equals(p.getId()))
                && active.stream().noneMatch(p->p.getId().equals(settings.getDefaultPolicyId()))) {
            defaultId=INITIAL_POLICY_ID;
        }
        ConfigUtil.finishDefaultUpgradePolicyInitialization(defaultId);
    }

    public synchronized QualityPolicyEngine.Policy savePolicy(String id,QualityPolicyEngine.Policy policy) {
        policies.validate(policy);
        if(id==null) { id=UUID.randomUUID().toString(); policy.setRevision(1); }
        else {
            var previous=repository.get("upgrade_policies",id,QualityPolicyEngine.Policy.class).orElseThrow(()->new IllegalArgumentException("规则不存在"));
            if(previous.getRevision()!=policy.getRevision()) UpgradeModeService.conflict(previous.getRevision());
            policy.setRevision(previous.getRevision()+1);
        }
        policy.setId(id); repository.save("upgrade_policies",id,null,null,"ACTIVE",policy.getRevision(),policy);
        repository.wakeTargetsForPolicy(id);
        return policy;
    }
    public synchronized void deletePolicy(String id,long expectedRevision) {
        String global=nonBlank(ConfigUtil.snapshot().getUpgrade().getDefaultPolicyId());
        DatabaseManager.transaction(connection -> {
            var policy=repository.get("upgrade_policies",id,QualityPolicyEngine.Policy.class)
                    .orElseThrow(()->new ApiProblemException(HttpStatus.NOT_FOUND,"UPGRADE_POLICY_NOT_FOUND","规则不存在或已删除",null,Map.of("policyId",id)));
            if(policy.getRevision()!=expectedRevision) UpgradeModeService.conflict(policy.getRevision());
            Map<String,Object> references=new LinkedHashMap<>();
            if(id.equals(global)) references.put("globalDefault",true);
            for(var subscription:ani.rss.util.other.AniUtil.ANI_LIST)
                if(id.equals(subscription.getQualityPolicyId())) references.put("subscription:"+subscription.getId(),subscription.getTitle());
            for(var campaign:repository.all("upgrade_campaigns",null,null,Campaign.class))
                if(!"DELETED".equals(campaign.getState())&&id.equals(campaign.getPolicyId())) references.put("campaign:"+campaign.getId(),campaign.getName());
            for(var target:repository.all("upgrade_targets",null,null,Target.class))
                if(id.equals(target.getPolicyOverride())) references.put("target:"+target.getId(),Objects.toString(target.getTitle(),target.getId()));
            for(var job:repository.all("upgrade_jobs",null,null,Job.class))
                if(id.equals(job.getPolicyId())&&(!Set.of(JobState.COMPLETED,JobState.CANCELLED,JobState.NOT_BETTER).contains(job.getState())||"CANCEL_STOP_PENDING".equals(job.getReasonCode())))
                    references.put("job:"+job.getId(),job.getState().name());
            if(!references.isEmpty()) throw new ApiProblemException(HttpStatus.CONFLICT,"UPGRADE_POLICY_IN_USE",
                    "规则正被全局默认、日期任务、作品覆盖或未完成执行引用，请先更换对应规则后再删除",null,Map.of("policyId",id,"references",references));
            // Preserve the last definition for historical audit, but never select it again.
            policy.setRevision(policy.getRevision()+1);
            repository.save("upgrade_policies",id,null,null,"DELETED",policy.getRevision(),policy);
            repository.event(id,"POLICY_DELETED","删除未被引用的质量规则，媒体文件保持不变");
            return null;
        });
    }
    public synchronized Campaign saveCampaign(String id,Campaign campaign) {
        if(campaign==null||campaign.getName()==null||campaign.getName().isBlank()||campaign.getName().length()>120)
            throw new IllegalArgumentException("请输入日期任务名称");
        Campaign previous=id==null?null:repository.get("upgrade_campaigns",id,Campaign.class).orElse(null);
        if(id!=null&&(previous==null||"DELETED".equals(previous.getState()))) throw new IllegalArgumentException("日期任务不存在");
        if(previous!=null&&previous.getRevision()!=campaign.getRevision()) UpgradeModeService.conflict(previous.getRevision());
        if(campaign.getCatalogSource()!=null&&!Set.of("MIKAN","DATE").contains(campaign.getCatalogSource())
                &&UpgradeSettings.blank(campaign.getScopeMode())) throw new IllegalArgumentException("目录来源无效");
        String scope=campaign.effectiveScopeMode();
        if(!Set.of("CURRENT_SEASON","QUARTER","DATE_RANGE").contains(scope)) throw new IllegalArgumentException("目录范围无效");
        campaign.setScopeMode(scope);
        boolean mikanScope=!"DATE_RANGE".equals(scope);
        campaign.setCatalogSource(mikanScope?"MIKAN":"DATE");
        Map<String,String> exclusions=Objects.requireNonNullElse(campaign.getExcludedMikanSubjects(),Map.of());
        Set<String> mikanExclusions=Objects.requireNonNullElse(campaign.getExcludedMikanIds(),Set.of());
        if(exclusions.size()>1000||exclusions.entrySet().stream().anyMatch(e->!validId(e.getKey())||!validId(e.getValue()))
                ||mikanExclusions.size()>1000||mikanExclusions.stream().anyMatch(value->!validId(value)))
            throw new IllegalArgumentException("取消作品的 Mikan 与 Bangumi ID 无效或数量过多");
        campaign.setExcludedMikanSubjects(mikanScope?new LinkedHashMap<>(exclusions):new LinkedHashMap<>());
        campaign.setExcludedMikanIds(mikanScope?new LinkedHashSet<>(mikanExclusions):new LinkedHashSet<>());
        LocalDate today=LocalDate.now(java.time.ZoneId.of(ConfigUtil.snapshot().getUpgrade().getTimezone()));
        campaign.setActiveYear(null); campaign.setActiveSeason(null);
        if("CURRENT_SEASON".equals(scope)) {
            campaign.setMikanYear(null); campaign.setMikanSeason(null);
            if(previous!=null&&"CURRENT_SEASON".equals(previous.effectiveScopeMode())) {
                campaign.setActiveYear(previous.getActiveYear()); campaign.setActiveSeason(previous.getActiveSeason());
                campaign.setStartDate(previous.getStartDate()); campaign.setEndDate(previous.getEndDate());
            }
            if(UpgradeSettings.blank(campaign.getStartDate())||UpgradeSettings.blank(campaign.getEndDate()))
                MikanQuarterCatalog.dates(campaign,today.withDayOfMonth(1).minusMonths((today.getMonthValue()-1)%3));
        } else {
            MikanQuarterCatalog.normalize(campaign);
            if("QUARTER".equals(scope)&&(previous==null||!"QUARTER".equals(previous.effectiveScopeMode())
                    ||!Objects.equals(previous.getMikanYear(),campaign.getMikanYear())||!Objects.equals(previous.getMikanSeason(),campaign.getMikanSeason())))
                mikan.validateSelection(campaign);
        }
        LocalDate start=campaignDate(campaign.getStartDate()), end=campaignDate(campaign.getEndDate());
        if(start.isAfter(end)) throw new IllegalArgumentException("起始日期不能晚于结束日期");
        if(UpgradeSettings.blank(campaign.getActionMode())) campaign.setActionMode(previous!=null?previous.effectiveActionMode()
                :(!"CURRENT_SEASON".equals(scope)&&end.isBefore(today)?"ARCHIVE_ONCE":"AUTO_UPGRADE"));
        if(!Set.of("ARCHIVE_ONCE","AUTO_UPGRADE").contains(campaign.getActionMode())) throw new IllegalArgumentException("任务动作无效");
        if(monitorOnly(campaign.getLibraryId())) campaign.setLibraryId("UNASSIGNED");
        else if(!ConfigUtil.snapshot().getUpgrade().hasLibrary(campaign.getLibraryId())) throw new IllegalArgumentException("请选择已配置媒体库，或使用仅订阅监测");
        String requested=nonBlank(campaign.getPolicyId());
        String effective=requested==null?nonBlank(ConfigUtil.snapshot().getUpgrade().getDefaultPolicyId()):requested;
        if(effective==null) throw new IllegalArgumentException("请先保存全局默认规则，或选择任务质量规则");
        repository.get("upgrade_policies",effective,QualityPolicyEngine.Policy.class).orElseThrow(()->new IllegalArgumentException("质量规则不存在"));
        campaign.setPolicyId(requested);
        if(id==null) { id=UUID.randomUUID().toString(); campaign.setCreatedAt(System.currentTimeMillis()); campaign.setRevision(1); }
        else {
            campaign.setCreatedAt(previous.getCreatedAt()); campaign.setRevision(previous.getRevision()+1);
        }
        final String savedId=id;
        try(var lease=UpgradeFileCoordinator.lease()) {
            return DatabaseManager.transaction(connection -> {
                var latest=repository.get("upgrade_campaigns",savedId,Campaign.class).orElse(null);
                if(previous!=null&&latest!=null&&latest.getRevision()!=previous.getRevision()) UpgradeModeService.conflict(latest.getRevision());
                if(latest!=null&&"CURRENT_SEASON".equals(campaign.effectiveScopeMode())&&"CURRENT_SEASON".equals(latest.effectiveScopeMode())) {
                    campaign.setActiveYear(latest.getActiveYear()); campaign.setActiveSeason(latest.getActiveSeason());
                    campaign.setStartDate(latest.getStartDate()); campaign.setEndDate(latest.getEndDate());
                }
                campaign.setId(savedId); campaign.setState(campaign.isEnabled()?"ENABLED":"PAUSED");
                repository.save("upgrade_campaigns",savedId,null,null,campaign.getState(),campaign.getRevision(),campaign);
                if(previous!=null&&(!Objects.equals(previous.effectiveScopeMode(),campaign.effectiveScopeMode())
                        ||"QUARTER".equals(scope)&&(!Objects.equals(previous.getMikanYear(),campaign.getMikanYear())
                        ||!Objects.equals(previous.getMikanSeason(),campaign.getMikanSeason()))))
                    repository.closeCampaignBindings(savedId);
                if(needsCatalogScan(previous,campaign)) {
                    resetCursor("catalog:"+savedId,savedId);
                    if("MIKAN".equals(campaign.getCatalogSource())) resetCursor("mikan-catalog:"+savedId,savedId);
                }
                Set<String> before=previous==null||previous.getExcludedMikanSubjects()==null?Set.of():new HashSet<>(previous.getExcludedMikanSubjects().values());
                Set<String> after=new HashSet<>(campaign.getExcludedMikanSubjects().values());
                Set<String> affected=new HashSet<>(after);
                affected.addAll(before);
                if(previous!=null&&Objects.equals(previous.getLibraryId(),campaign.getLibraryId()))
                    affected.removeIf(sid->before.contains(sid)==after.contains(sid));
                for(String sid:affected) for(Target target:repository.targetsForSubject(sid)) {
                    if(!Objects.equals(target.getLibraryId(),campaign.getLibraryId())&&(previous==null||!Objects.equals(previous.getLibraryId(),target.getLibraryId()))) continue;
                    target.setNextScan(0);
                    target.setRevision(target.getRevision()+1);
                    repository.save("upgrade_targets",target.getId(),target.getLibraryId(),target.getSubjectId()+":"+target.getLibraryId(),target.getState(),target.getRevision(),target);
                }
                if(previous!=null) repository.wakeTargetsForLibrary(previous.getLibraryId());
                repository.wakeTargetsForLibrary(campaign.getLibraryId());
                return campaign;
            });
        }
    }
    private static boolean validId(String value) { return value!=null&&value.matches("[0-9]{1,18}"); }

    private static LocalDate campaignDate(String value) {
        if(UpgradeSettings.blank(value)) throw new IllegalArgumentException("请输入有效任务日期");
        try { return LocalDate.parse(value); }
        catch(java.time.format.DateTimeParseException error) { throw new IllegalArgumentException("请输入有效任务日期",error); }
    }

    public synchronized void deleteCampaign(String id,long expectedRevision) {
        try(var lease=UpgradeFileCoordinator.lease()) {
            DatabaseManager.transaction(connection -> {
                Campaign campaign=repository.get("upgrade_campaigns",id,Campaign.class).orElseThrow(()->new IllegalArgumentException("日期任务不存在"));
                if(campaign.getRevision()!=expectedRevision) UpgradeModeService.conflict(campaign.getRevision());
                if("DELETED".equals(campaign.getState())) return null;
                campaign.setEnabled(false); campaign.setState("DELETED"); campaign.setRevision(campaign.getRevision()+1);
                repository.save("upgrade_campaigns",id,null,null,"DELETED",campaign.getRevision(),campaign);
                repository.wakeTargetsForLibrary(campaign.getLibraryId());
                return null;
            });
        }
    }

    private void resetCursor(String id,String campaign) {
        Cursor cursor=new Cursor(); cursor.setId(id); cursor.setScope(campaign);
        repository.save("upgrade_scan_cursors",id,campaign,null,"PENDING",1,cursor);
    }
    public static boolean needsCatalogScan(Campaign previous,Campaign current) {
        return previous==null||!Objects.equals(previous.getStartDate(),current.getStartDate())
                ||!Objects.equals(previous.getEndDate(),current.getEndDate())||!Objects.equals(previous.getLibraryId(),current.getLibraryId())
                ||!Objects.equals(previous.effectiveScopeMode(),current.effectiveScopeMode())
                ||previous.isIncludeBangumiSupplement()!=current.isIncludeBangumiSupplement()
                ||!Objects.equals(previous.getAllowedTypes(),current.getAllowedTypes())
                ||!Objects.equals(previous.getExcludedMikanIds(),current.getExcludedMikanIds())
                ||!Objects.equals(previous.getExcludedMikanSubjects(),current.getExcludedMikanSubjects());
    }
    public QualityPolicyEngine.Policy effectivePolicy(Target target) {
        return effectivePolicy(target,selectCampaign(target));
    }
    QualityPolicyEngine.Policy effectivePolicy(Target target,Campaign selected) {
        String id=nonBlank(target.getPolicyOverride());
        target.setCampaignId(selected==null||target.isExcluded()?null:selected.getId());
        if(id==null&&selected!=null) id=nonBlank(selected.getPolicyId());
        if(id==null) id=nonBlank(ConfigUtil.snapshot().getUpgrade().getDefaultPolicyId());
        if(id==null) throw new IllegalArgumentException("请保存全局默认规则或日期任务规则");
        return repository.get("upgrade_policies",id,QualityPolicyEngine.Policy.class).orElseThrow();
    }
    public boolean eligible(Target target) {
        if(target.isExcluded()) return false;
        return selectCampaign(target)!=null;
    }
    public boolean excludedBySelection(Target target) {
        return !eligible(target)&&repository.all("upgrade_campaigns",null,"ENABLED",Campaign.class).stream()
                .anyMatch(c->Objects.equals(c.getLibraryId(),target.getLibraryId())&&excluded(target,c));
    }
    Campaign selectCampaign(Target target) {
        return selectCampaign(target,repository.all("upgrade_campaigns",null,"ENABLED",Campaign.class));
    }
    /** Recompute the displayed selection without changing stored targets or queues. */
    public void refreshCampaignSelection(List<Target> targets) {
        List<Campaign> enabled=repository.all("upgrade_campaigns",null,"ENABLED",Campaign.class);
        for(Target target:targets) {
            Campaign selected=target.isExcluded()?null:selectCampaign(target,enabled);
            target.setCampaignId(selected==null?null:selected.getId());
        }
    }
    private static String nonBlank(String value) { return value==null||value.isBlank()?null:value.trim(); }
    public static boolean monitorOnly(String libraryId) { return libraryId==null||libraryId.isBlank()||"UNASSIGNED".equals(libraryId); }
    private Campaign selectCampaign(Target target,List<Campaign> enabled) {
        if(target.isExcluded()) return null;
        return enabled.stream()
                .filter(c->c.isEnabled()&&!"DELETED".equals(c.getState())&&Objects.equals(c.getLibraryId(),target.getLibraryId()))
                .filter(c->!excluded(target,c)&&matches(target,c))
                .sorted(Comparator.comparingInt(Campaign::getPriority).reversed().thenComparingLong(Campaign::getCreatedAt).thenComparing(Campaign::getId)).findFirst().orElse(null);
    }

    private boolean excluded(Target target,Campaign campaign) {
        if(campaign.excludesSubject(target.getSubjectId())) return true;
        Set<String> ids=campaign.getExcludedMikanIds();
        if(ids==null||ids.isEmpty()) return false;
        var binding=repository.includedBinding(target.getId(),campaign.getId()).orElse(null);
        if(binding==null) return false;
        String mikanId=UpgradeHttp.string(binding,"mikanId");
        if(mikanId!=null) return ids.contains(mikanId);
        return target.getVerifiedRssUrls().stream().anyMatch(feed->MikanQuarterCatalog.feedMatches(feed,ids));
    }

    boolean fromPriorSeason(Target target,Campaign campaign) {
        if(!"CURRENT_SEASON".equals(campaign.effectiveScopeMode())||campaign.getActiveYear()==null) return false;
        var binding=repository.includedBinding(target.getId(),campaign.getId()).orElse(null);
        String year=UpgradeHttp.string(binding,"mikanYear"), season=UpgradeHttp.string(binding,"mikanSeason");
        return year!=null&&(!year.equals(campaign.getActiveYear().toString())||!Objects.equals(season,campaign.getActiveSeason()));
    }

    private boolean matches(Target target,Campaign campaign) {
        boolean dateRange="DATE_RANGE".equals(campaign.effectiveScopeMode());
        if(!dateRange&&repository.includedBinding(target.getId(),campaign.getId()).isPresent()) return true;
        if(!dateRange&&!campaign.isIncludeBangumiSupplement()) return false;
        String premiere=target.getPremiereDate();
        return premiere!=null&&premiere.compareTo(campaign.getStartDate())>=0&&premiere.compareTo(campaign.getEndDate())<=0
                &&(!dateRange||campaign.allowsType(target.getType()));
    }
}
