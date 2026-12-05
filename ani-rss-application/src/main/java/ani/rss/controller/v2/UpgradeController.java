package ani.rss.controller.v2;

import ani.rss.annotation.Auth;
import ani.rss.commons.GsonStatic;
import ani.rss.exception.ApiProblemException;
import ani.rss.upgrade.*;
import ani.rss.upgrade.UpgradeModels.*;
import ani.rss.util.other.ConfigUtil;
import com.google.gson.Gson;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/v2/upgrade")
public class UpgradeController {
    private static final Gson SIMULATION_JSON=GsonStatic.GSON.newBuilder().serializeNulls().create();
    private final UpgradeRepository repository;
    private final UpgradeModeService modes;
    private final UpgradeCampaignService campaigns;
    private final QualityPolicyEngine engine;
    private final UpgradeScheduler scheduler;
    private final UpgradeCommitService commits;
    private final EmbyLibraryIndexService emby;
    private final LocalLibraryIndexService local;
    private final MediaInventoryService inventory;
    private final AiAnalysisClient ai;
    private final MediaVerificationService media;
    private volatile long dependencyAt;
    private volatile Map<String,Boolean> dependencies=Map.of();
    public UpgradeController(UpgradeRepository repository,UpgradeModeService modes,UpgradeCampaignService campaigns,QualityPolicyEngine engine,
                             UpgradeScheduler scheduler,UpgradeCommitService commits,EmbyLibraryIndexService emby,AiAnalysisClient ai,MediaVerificationService media,
                             LocalLibraryIndexService local,MediaInventoryService inventory) {
        this.repository=repository; this.modes=modes; this.campaigns=campaigns; this.engine=engine; this.scheduler=scheduler; this.commits=commits; this.emby=emby; this.ai=ai; this.media=media; this.local=local; this.inventory=inventory;
    }
    @Auth @GetMapping("/status") public Map<String,Object> status() {
        campaigns.ensureDefaultPolicyInitialized();
        var settings=ConfigUtil.snapshot().getUpgrade();
        if(dependencyAt<System.currentTimeMillis()-30000) {
            dependencies=Map.of("ffprobe",media.available(settings.getFfprobe()),"ffmpeg",media.available(settings.getFfmpeg())); dependencyAt=System.currentTimeMillis();
        }
        return Map.ofEntries(Map.entry("mode",modes.mode()),Map.entry("jobs",repository.counts("upgrade_jobs")),Map.entry("targets",repository.counts("upgrade_targets")),
                Map.entry("candidates",repository.counts("upgrade_releases")),Map.entry("dependencies",dependencies),Map.entry("aiEnabled",settings.isAiEnabled()),
                Map.entry("commitInProgress",UpgradeCommitService.committing()||UpgradeFileCoordinator.recoveryPending()),Map.entry("scanCursors",repository.list("upgrade_scan_cursors",null,null,0,200,Cursor.class)),
                Map.entry("aiUsage",repository.get("upgrade_ai_cache","usage:"+java.time.LocalDate.now(java.time.ZoneId.of(settings.getTimezone())),com.google.gson.JsonObject.class).orElseGet(com.google.gson.JsonObject::new)),
                Map.entry("aiTested",DeepSeekAnalysisClient.tested(settings)),Map.entry("coverageMetrics",repository.coverageMetrics()));
    }
    public record ModeRequest(UpgradeMode mode,long expectedRevision) {}
    @Auth @PutMapping("/mode") public UpgradeModeService.ModeView mode(@RequestBody ModeRequest request) { return modes.switchMode(request.mode(),request.expectedRevision()); }
    @Auth @GetMapping("/policies") public List<QualityPolicyEngine.Policy> policies() {
        campaigns.ensureDefaultPolicyInitialized();
        return campaigns.listPolicies();
    }
    @Auth @GetMapping("/policy-presets") public QualityPolicyPresets.Catalog policyPresets() { return QualityPolicyPresets.catalog(); }
    @Auth @PostMapping("/policies") public QualityPolicyEngine.Policy createPolicy(@RequestBody QualityPolicyEngine.Policy p) { return campaigns.savePolicy(null,p); }
    @Auth @PutMapping("/policies/{id}") public QualityPolicyEngine.Policy updatePolicy(@PathVariable String id,@RequestBody QualityPolicyEngine.Policy p) { return campaigns.savePolicy(id,p); }
    @Auth @DeleteMapping("/policies/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void deletePolicy(@PathVariable String id,@RequestParam long expectedRevision) { campaigns.deletePolicy(id,expectedRevision); }

    public record SimulationRequest(QualityPolicyEngine.Policy policy,String existingTitle,List<String> candidateTitles) {
        public SimulationRequest {
            policy=copyPolicy(policy);
            candidateTitles=candidateTitles==null?null:Collections.unmodifiableList(new ArrayList<>(candidateTitles));
        }
        @Override public QualityPolicyEngine.Policy policy() { return copyPolicy(policy); }

        private static QualityPolicyEngine.Policy copyPolicy(QualityPolicyEngine.Policy policy) {
            return SIMULATION_JSON.fromJson(SIMULATION_JSON.toJsonTree(policy),QualityPolicyEngine.Policy.class);
        }
    }
    private record ParsedTitle(Set<String> groups,Integer resolution,Set<String> languages,String subtitleLayout,
                               String subtitlePackaging,String subtitleFormat,String sourceType,String codec,String bitDepth,
                               String hdr,String audioCodec,String container,Integer correction,Integer season,Set<String> episodes,
                               String chapterType) {
        static ParsedTitle from(Release r) {
            return new ParsedTitle(new TreeSet<>(r.getGroups()),r.getResolution(),new TreeSet<>(r.getLanguages()),r.getSubtitleLayout(),
                    r.getSubtitlePackaging(),r.getSubtitleFormat(),r.getSourceType(),r.getCodec(),r.getBitDepth(),r.getHdr(),
                    r.getAudioCodec(),r.getContainer(),r.getCorrection(),r.getSeason(),new TreeSet<>(r.getEpisodes()),r.getChapterType());
        }
    }
    private record Sample(Release release,ParsedTitle parsed,boolean episodeAssumed) {}
    private record ExistingSample(String title,ParsedTitle parsed) {}
    private record SimulatedResult(int index,String title,boolean episodeAssumed,ParsedTitle parsed,
                                   QualityPolicyEngine.Verdict verdict,String reasonCode,String decisiveField,
                                   List<String> explanation,Integer rank) {}
    private record SimulationResponse(ExistingSample existing,int winnerIndex,List<SimulatedResult> results) {}

    @Auth @PostMapping(value="/policies/simulate",produces=MediaType.APPLICATION_JSON_VALUE)
    public String simulate(@RequestBody SimulationRequest request) {
        var policy=request.policy();
        engine.validate(policy);
        var titles=request.candidateTitles();
        if(titles==null||titles.isEmpty()||titles.size()>20||titles.stream().anyMatch(t->t==null||t.isBlank()||t.length()>500))
            throw new IllegalArgumentException("请输入 1 至 20 条候选标题，每条最多 500 字符");
        String existingTitle=request.existingTitle();
        if(existingTitle!=null&&existingTitle.length()>500)
            throw new IllegalArgumentException("已有版本标题最多 500 字符");

        var parser=new ReleaseAnalysisService();
        Sample existing=existingTitle==null||existingTitle.isBlank()?null:parseSample(parser,existingTitle);
        Release baseline=existing==null?null:existing.release();
        var samples=titles.stream().map(title->parseSample(parser,title)).toList();
        var decisions=samples.stream().map(sample->engine.evaluateSimulation(policy,sample.release(),baseline)).toList();
        List<Integer> upgrades=new ArrayList<>();
        for(int i=0;i<decisions.size();i++)
            if(decisions.get(i).verdict()==QualityPolicyEngine.Verdict.UPGRADE) upgrades.add(i);
        Integer[] ranks=rankUpgrades(policy,samples,upgrades);
        List<SimulatedResult> results=new ArrayList<>();
        for(int i=0;i<samples.size();i++) {
            var sample=samples.get(i);
            var decision=decisions.get(i);
            results.add(new SimulatedResult(i,titles.get(i),sample.episodeAssumed(),sample.parsed(),decision.verdict(),
                    decision.reasonCode(),decision.decisiveField(),decision.explanation(),ranks[i]));
        }
        var existingResult=existing==null?null:new ExistingSample(existingTitle,existing.parsed());
        return SIMULATION_JSON.toJson(new SimulationResponse(existingResult,upgrades.isEmpty()?-1:upgrades.get(0),results));
    }

    private static Sample parseSample(ReleaseAnalysisService parser,String title) {
        Release release=parser.parse(title,"sim","SIMULATION");
        ParsedTitle parsed=ParsedTitle.from(release);
        boolean assumed=release.getEpisodes().isEmpty();
        if(assumed) release.getEpisodes().add("1");
        return new Sample(release,parsed,assumed);
    }

    private Integer[] rankUpgrades(QualityPolicyEngine.Policy policy,List<Sample> samples,List<Integer> upgrades) {
        // Pairwise losses keep ambiguous evidence out of a Comparator contract. Ties follow input order.
        int[] losses=new int[samples.size()];
        for(int i=0;i<upgrades.size();i++) {
            int a=upgrades.get(i);
            for(int j=i+1;j<upgrades.size();j++) {
                int b=upgrades.get(j);
                Release first=samples.get(a).release(), second=samples.get(b).release();
                if(engine.evaluateSimulation(policy,first,second).verdict()==QualityPolicyEngine.Verdict.UPGRADE) losses[b]++;
                else if(engine.evaluateSimulation(policy,second,first).verdict()==QualityPolicyEngine.Verdict.UPGRADE) losses[a]++;
            }
        }
        upgrades.sort(Comparator.comparingInt(index->losses[index]));
        Integer[] ranks=new Integer[samples.size()];
        for(int i=0;i<upgrades.size();i++) ranks[upgrades.get(i)]=i+1;
        return ranks;
    }

    public record Preview(Release candidate,Release current) {
        public Preview { candidate=UpgradeModels.snapshot(candidate,Release.class); current=UpgradeModels.snapshot(current,Release.class); }
        @Override public Release candidate() { return UpgradeModels.snapshot(candidate,Release.class); }
        @Override public Release current() { return UpgradeModels.snapshot(current,Release.class); }
    }
    public record DraftPreview(QualityPolicyEngine.Policy policy,Release candidate,Release current) {
        public DraftPreview { policy=UpgradeModels.snapshot(policy,QualityPolicyEngine.Policy.class); candidate=UpgradeModels.snapshot(candidate,Release.class); current=UpgradeModels.snapshot(current,Release.class); }
        @Override public QualityPolicyEngine.Policy policy() { return UpgradeModels.snapshot(policy,QualityPolicyEngine.Policy.class); }
        @Override public Release candidate() { return UpgradeModels.snapshot(candidate,Release.class); }
        @Override public Release current() { return UpgradeModels.snapshot(current,Release.class); }
    }
    @Auth @PostMapping("/evaluate") public QualityPolicyEngine.Decision draft(@RequestBody DraftPreview preview) { return engine.evaluate(preview.policy(),preview.candidate(),preview.current()); }
    @Auth @GetMapping("/versions") public Page<Version> versions(@RequestParam String targetId,@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="50") int limit) { return page("upgrade_versions",targetId,null,offset,limit,Version.class); }
    public record Protect(boolean protectedVersion) {}
    @Auth @PutMapping("/versions/{id}/protection") public Version protection(@PathVariable String id,@RequestBody Protect request) {
        try(var lease=UpgradeFileCoordinator.lease()) { Version version=repository.get("upgrade_versions",id,Version.class).orElseThrow(); version.setProtectedVersion(request.protectedVersion()); repository.save("upgrade_versions",id,version.getTargetId(),null,version.isActive()?"ACTIVE":"RETIRED",1,version); repository.event(id,"VERSION_PROTECTION","更新版本保护状态"); return version; }
    }
    @Auth @PostMapping("/emby/import-notification") public Object importEmby() {
        var config=ConfigUtil.snapshot();
        var existing=config.getNotificationConfigList().stream().filter(n->n.getNotificationType()==ani.rss.enums.NotificationTypeEnum.EMBY_REFRESH&&n.getEmbyHost()!=null&&!n.getEmbyHost().isBlank()).findFirst().orElseThrow(()->new IllegalArgumentException("尚无可导入的 Emby 通知连接"));
        config.getUpgrade().setEmbyUrl(existing.getEmbyHost()); config.getUpgrade().setEmbyApiKey(existing.getEmbyApiKey()); config.getUpgrade().setLibraryIds(new ArrayList<>(existing.getEmbyRefreshViewIds())); ConfigUtil.syncExpected(config,config.getUpgradeModeRevision()); return Map.of("imported",true);
    }
    @Auth @PostMapping("/policies/{id}/evaluate") public QualityPolicyEngine.Decision evaluate(@PathVariable String id,@RequestBody Preview preview) {
        return engine.evaluate(repository.get("upgrade_policies",id,QualityPolicyEngine.Policy.class).orElseThrow(),preview.candidate(),preview.current());
    }
    @Auth @GetMapping("/campaigns") public List<Campaign> campaigns() { return repository.all("upgrade_campaigns",null,null,Campaign.class).stream().filter(c->!"DELETED".equals(c.getState())).limit(200).toList(); }
    @Auth @GetMapping("/mikan/seasons") public Object mikanSeasons() { return campaigns.mikanSeasons(); }
    @Auth @GetMapping("/mikan/exclusion-subject") public Map<String,String> exclusionSubject(@RequestParam String mikanId) {
        try { return Map.of("mikanId",mikanId,"subjectId",campaigns.exclusionSubject(mikanId)); }
        catch(UpgradeHttp.SourceFailure e) { throw new ani.rss.exception.ApiProblemException(HttpStatus.BAD_GATEWAY,
                "MIKAN_EXCLUSION_LOOKUP_FAILED","无法核对该作品的 Bangumi 身份，请检查来源后重试",null,Map.of("retryable",e.retryable())); }
    }
    @Auth @GetMapping("/mikan/preview") public Object mikanPreview(@RequestParam int year,@RequestParam String season) { return campaigns.mikanPreview(year,season); }
    @Auth @PostMapping("/campaigns") public Campaign createCampaign(@RequestBody Campaign c) { Campaign saved=campaigns.saveCampaign(null,c); if(saved.isEnabled()) scheduler.enqueue("CATALOG",saved.getId()); return saved; }
    @Auth @PutMapping("/campaigns/{id}") public Campaign updateCampaign(@PathVariable String id,@RequestBody Campaign c) {
        Campaign previous=repository.get("upgrade_campaigns",id,Campaign.class).orElseThrow();
        Campaign saved=campaigns.saveCampaign(id,c);
        if(saved.isEnabled()&&(!previous.isEnabled()||UpgradeCampaignService.needsCatalogScan(previous,saved))) scheduler.enqueue("CATALOG",id);
        return saved;
    }
    @Auth @DeleteMapping("/campaigns/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteCampaign(@PathVariable String id,@RequestParam long expectedRevision) { campaigns.deleteCampaign(id,expectedRevision); }

    @Auth @PostMapping("/campaigns/{id}/scan") @ResponseStatus(HttpStatus.ACCEPTED) public Job scan(@PathVariable String id) {
        Campaign c=repository.get("upgrade_campaigns",id,Campaign.class).orElseThrow();
        if(!c.isEnabled()||"DELETED".equals(c.getState())) throw new IllegalArgumentException("目录任务已停用");
        Cursor cursor=new Cursor(); cursor.setId("catalog:"+id); cursor.setScope(id); repository.save("upgrade_scan_cursors",cursor.getId(),id,null,"PENDING",1,cursor);
        if("MIKAN".equals(c.getCatalogSource())) { Cursor mikanCursor=new Cursor(); mikanCursor.setId("mikan-catalog:"+id); mikanCursor.setScope(id); repository.save("upgrade_scan_cursors",mikanCursor.getId(),id,null,"PENDING",1,mikanCursor); }
        return scheduler.enqueue("CATALOG",c.getId());
    }
    public record Page<T>(List<T> items,int offset,int limit,boolean hasMore) { public Page { items=List.copyOf(items); } }
    private <T> Page<T> page(String table,String parent,String state,int offset,int limit,Class<T> type) {
        List<T> rows=repository.list(table,parent,state,offset,limit,type); return new Page<>(rows,offset,limit,rows.size()==limit);
    }
    @Auth @GetMapping("/targets") public Page<Target> targets(@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="50") int limit) {
        Page<Target> result=page("upgrade_targets",null,null,offset,limit,Target.class); campaigns.refreshCampaignSelection(result.items()); return result;
    }
    @Auth @PostMapping("/targets/{id}/takeover")
    public UpgradeScheduler.TakeoverResult takeover(@PathVariable String id) { return scheduler.takeover(id); }

    @Auth @PostMapping("/targets/{id}/reanalyze") public Map<String,Object> reanalyze(@PathVariable String id) {
        Target target=repository.get("upgrade_targets",id,Target.class).orElseThrow();
        scheduler.reanalyzeTarget(target);
        return Map.of("targetId",id,"candidateCount",repository.all("upgrade_releases",id,null,Release.class).size());
    }
    @Auth @GetMapping("/targets/{id}/coverage") public Map<String,Object> coverage(@PathVariable String id) {
        Target target=repository.get("upgrade_targets",id,Target.class).orElseThrow();
        return UpgradeCoverageService.assess(repository,target,campaigns.effectivePolicy(target));
    }
    public record TargetOverride(String policyId,boolean excluded,String embySeriesId,Integer season,Map<String,String> episodeMapping,List<String> rssUrls,String libraryId) {
        public TargetOverride { episodeMapping=episodeMapping==null?null:Map.copyOf(episodeMapping); rssUrls=rssUrls==null?null:List.copyOf(rssUrls); }
    }
    @Auth @PutMapping("/targets/{id}/override") public Target override(@PathVariable String id,@RequestBody TargetOverride request) {
        Target target=repository.get("upgrade_targets",id,Target.class).orElseThrow();
        if(request.libraryId()!=null&&!request.libraryId().equals(target.getLibraryId())) {
            if(!"UNASSIGNED".equals(target.getLibraryId())) throw new IllegalArgumentException("已关联的目标不能直接转库；请在对应媒体库建立独立目标");
            if(!ConfigUtil.snapshot().getUpgrade().hasLibrary(request.libraryId())) throw new IllegalArgumentException("请选择已配置媒体库");
            Target duplicate=repository.identity("upgrade_targets",target.getSubjectId()+":"+request.libraryId(),Target.class).orElse(null);
            if(duplicate!=null&&!duplicate.getId().equals(id)) throw new ani.rss.exception.ApiProblemException(HttpStatus.CONFLICT,"UPGRADE_TARGET_LIBRARY_CONFLICT","该作品已有对应媒体库档案，请使用已有目标",null,Map.of("targetId",duplicate.getId()));
            target.setLibraryId(request.libraryId()); target.setOutputRoot(SubjectEpisodeResolver.isMovie(target)?ConfigUtil.snapshot().getUpgrade().getMovieRoot():ConfigUtil.snapshot().getUpgrade().getTvRoot());
            target.setState("WAITING_PREMIERE_EVIDENCE");
        }
        if(request.policyId()!=null&&!request.policyId().isBlank()) repository.get("upgrade_policies",request.policyId(),QualityPolicyEngine.Policy.class).orElseThrow();
        target.setReachedTopQuality(false); target.setTopQualityPolicyFingerprint(null); target.setNextScan(0);
        target.setPolicyOverride(request.policyId()); target.setExcluded(request.excluded()); target.setEmbySeriesId(request.embySeriesId());
        if(request.season()!=null&&(request.season()<0||request.season()>1000)) throw new IllegalArgumentException("季编号无效");
        target.setSeason(request.season());
        if(request.episodeMapping()!=null) { if(request.episodeMapping().size()>1000) throw new IllegalArgumentException("章节映射过多"); target.setEpisodeMapping(request.episodeMapping()); }
        if(request.rssUrls()!=null) { if(request.rssUrls().size()>20) throw new IllegalArgumentException("RSS 源过多"); request.rssUrls().forEach(UpgradeHttp::resourceUrl); target.setRssUrls(request.rssUrls()); }
        target.setRevision(target.getRevision()+1);
        repository.save("upgrade_targets",id,target.getLibraryId(),target.getSubjectId()+":"+target.getLibraryId(),target.getState(),target.getRevision(),target);
        repository.event(id,"TARGET_OVERRIDE","更新作品映射、规则或持久排除状态");
        if(!target.isExcluded()&&!"UNASSIGNED".equals(target.getLibraryId())) scheduler.enqueue("TARGET",id); return target;
    }
    @Auth @GetMapping("/candidates") public Page<Release> candidates(@RequestParam(required=false) String targetId,@RequestParam(required=false) String state,@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="50") int limit) {
        return page("upgrade_releases",targetId,state,offset,limit,Release.class);
    }
    @Auth @GetMapping("/preview") public Map<String,Object> preview(@RequestParam(required=false) String targetId,@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="50") int limit) {
        List<Release> releases=repository.list("upgrade_releases",targetId,null,offset,limit,Release.class);
        List<Map<String,Object>> decisions=new ArrayList<>(); Map<String,Long> reasons=new TreeMap<>();
        for(Release release:releases) {
            if("MERGED".equals(release.getState())) continue;
            Target target=repository.get("upgrade_targets",release.getTargetId(),Target.class).orElse(null); if(target==null) continue;
            var policy=campaigns.effectivePolicy(target);
            List<Version> baselines=repository.all("upgrade_versions",target.getId(),"ACTIVE",Version.class).stream().filter(v->"VIDEO".equals(v.getKind())).toList();
            List<Version> overlaps=baselines.stream().filter(v->v.getAttributes()!=null&&Objects.equals(v.getAttributes().getChapterType(),release.getChapterType())&&!Collections.disjoint(v.getAttributes().getEpisodes(),release.getEpisodes())).toList();
            if(overlaps.isEmpty()) {
                var decision=engine.evaluate(policy,release,null); reasons.merge(decision.reasonCode(),1L,Long::sum);
                decisions.add(previewRow(target,release,policy,null,decision));
            } else for(Version version:overlaps) {
                var decision=engine.evaluate(policy,release,version.getAttributes()); reasons.merge(decision.reasonCode(),1L,Long::sum);
                decisions.add(previewRow(target,release,policy,version,decision));
            }
        }
        return Map.of("generatedAt",System.currentTimeMillis(),"readOnly",true,"offset",offset,"limit",limit,"hasMore",releases.size()==limit,"decisions",decisions,"reasonDistribution",reasons);
    }
    private Map<String,Object> previewRow(Target target,Release release,QualityPolicyEngine.Policy policy,Version current,QualityPolicyEngine.Decision decision) {
        return Map.of("targetId",target.getId(),"subjectId",target.getSubjectId(),"title",target.getTitle(),"candidate",release,"currentVersion",current==null?Map.of():current,
                "policyId",Objects.toString(policy.getId(),"default"),"policyRevision",policy.getRevision(),"decision",decision,"indexFresh",inventory.isFresh(target.getLibraryId()),"protectedVersion",current!=null&&current.isProtectedVersion());
    }
    public record CandidateCorrection(String subjectId,Set<String> episodes,Integer season,Set<String> groups,Set<String> languages,
            String subtitleLayout,String subtitlePackaging,Integer resolution,String chapterType,String contentEdition) {
        public CandidateCorrection { episodes=episodes==null?null:Set.copyOf(episodes); groups=groups==null?null:Set.copyOf(groups); languages=languages==null?null:Set.copyOf(languages); }
    }
    @Auth @PostMapping("/candidates/{id}/resolve") public Release resolve(@PathVariable String id,@RequestBody CandidateCorrection correction) {
        Release r=repository.get("upgrade_releases",id,Release.class).orElseThrow();
        if(correction.subjectId()!=null&&!Objects.equals(correction.subjectId(),r.getSubjectId())) throw new ani.rss.exception.ApiProblemException(HttpStatus.CONFLICT,"UPGRADE_RESOURCE_IDENTITY_CONFLICT","作品身份冲突，不能绕过验证",null,Map.of("candidateId",id));
        if(correction.episodes()==null||correction.episodes().size()>500) throw new IllegalArgumentException("章节数量无效");
        correction.episodes().forEach(e->{ if(!"MOVIE".equals(e)) ReleaseAnalysisService.number(e); });
        if(correction.season()!=null&&(correction.season()<0||correction.season()>1000)||correction.resolution()!=null&&(correction.resolution()<1||correction.resolution()>16384)) throw new IllegalArgumentException("季或分辨率无效");
        if(correction.languages()!=null&&!Set.of("CHS","CHT","JPN","ZHO").containsAll(correction.languages())) throw new IllegalArgumentException("字幕语言无效");
        if(correction.chapterType()!=null&&!Set.of("NORMAL","SPECIAL","EXTRA","OTHER","MOVIE").contains(correction.chapterType())) throw new IllegalArgumentException("章节类型无效");
        if(correction.contentEdition()!=null&&!Set.of("MAIN","DIRECTORS_CUT","RECAP","EXTENDED").contains(correction.contentEdition())) throw new IllegalArgumentException("内容版本无效");
        if(correction.groups()!=null&&(correction.groups().size()>30||correction.groups().stream().anyMatch(g->g==null||g.isBlank()||g.length()>100))) throw new IllegalArgumentException("字幕组无效");
        if(correction.subtitleLayout()!=null&&!Set.of("BILINGUAL","MONOLINGUAL").contains(correction.subtitleLayout())) throw new IllegalArgumentException("字幕布局无效");
        if(correction.subtitlePackaging()!=null&&!Set.of("HARD","SOFT","EXTERNAL").contains(correction.subtitlePackaging())) throw new IllegalArgumentException("字幕封装无效");
        r.setEpisodes(new TreeSet<>(correction.episodes().stream().map(e->"MOVIE".equals(e)?e:ReleaseAnalysisService.number(e)).toList())); r.setSeason(correction.season());
        if(correction.groups()!=null) r.setGroups(new TreeSet<>(correction.groups())); if(correction.languages()!=null) r.setLanguages(new TreeSet<>(correction.languages()));
        r.setSubtitleLayout(correction.subtitleLayout()); r.setSubtitlePackaging(correction.subtitlePackaging()); r.setResolution(correction.resolution());
        if(correction.chapterType()!=null) r.setChapterType(correction.chapterType()); if(correction.contentEdition()!=null) r.setContentEdition(correction.contentEdition());
        r.setState("ANALYZING"); r.setRevision(r.getRevision()+1); r.getEvidence().add(new Evidence("USER_CORRECTION","fields","人工修正后仍需实际文件校验"));
        if(correction.subjectId()!=null) r.getEvidence().add(new Evidence("USER_CORRECTION","identity","人工确认作品身份，仍需实际文件校验"));
        repository.save("upgrade_releases",id,r.getTargetId(),r.getTargetId()+":"+(r.getInfoHash()==null?r.getSource()+":"+r.getSourceId():r.getInfoHash()),r.getState(),r.getRevision(),r);
        scheduler.enqueue("TARGET",r.getTargetId()); return r;
    }
    @Auth @GetMapping("/jobs") public Page<Job> jobs(@RequestParam(required=false) String targetId,@RequestParam(required=false) String state,@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="50") int limit) {
        return page("upgrade_jobs",targetId,state,offset,limit,Job.class);
    }
    @Auth @GetMapping("/jobs/{id}") public Map<String,Object> job(@PathVariable String id) {
        return Map.of("job",repository.get("upgrade_jobs",id,Job.class).orElseThrow(),"files",repository.all("upgrade_job_files",id,null,JobFile.class),"events",repository.list("upgrade_events",id,null,0,200,Map.class),"commitLocks",new ChapterCommitLockService().list(id));
    }
    @Auth @PostMapping("/jobs/{id}/retry") public Job retry(@PathVariable String id) {
        Job job=repository.get("upgrade_jobs",id,Job.class).orElseThrow();
        if(job.getState()==JobState.COMPLETED) return job;
        if("CANCEL_STOP_PENDING".equals(job.getReasonCode())) { job.setRetryAt(0); commits.saveJob(job); return job; }
        if(!job.isRetryable()&&job.getState()!=JobState.PAUSED&&job.getState()!=JobState.NEEDS_REVIEW) throw new IllegalArgumentException("当前阶段不可重试");
        if(!Set.of(JobState.INSTALLING,JobState.INSTALLED,JobState.CLEANING_OLD,JobState.CLEANUP_PENDING).contains(job.getState())) job.setState(job.getRemoteTaskId()==null?JobState.QUEUED:JobState.DOWNLOADING);
        repository.resetCancellation(id);
        job.setRetryAt(0); commits.saveJob(job); return job;
    }
    public record ResolveCleanupRequest(String action) {}
    @Auth @PostMapping("/jobs/{id}/resolve-cleanup")
    public Job resolveCleanup(@PathVariable String id,@RequestBody ResolveCleanupRequest request) throws java.io.IOException {
        return commits.resolveCleanup(id,request.action());
    }
    @Auth @PostMapping("/jobs/{id}/cancel") public Job cancel(@PathVariable String id) {
        try(var lease=UpgradeFileCoordinator.lease()) {
        Job job=repository.get("upgrade_jobs",id,Job.class).orElseThrow();
        if(Set.of(JobState.INSTALLING,JobState.INSTALLED,JobState.CLEANING_OLD,JobState.CLEANUP_PENDING,JobState.COMPLETED).contains(job.getState()))
            throw new IllegalArgumentException("文件提交已开始，需先收敛当前提交");
        repository.requestCancellation(id); job.setState(JobState.CANCELLED); job.setMessage("已取消，保留已下载文件"); commits.saveJob(job); return job;
        }
    }
    @Auth @GetMapping("/local/test") public Map<String,Object> localTest() { return local.testLocal(); }

    @Auth @PostMapping("/emby/test")
    public Map<String,Object> embyTest(@RequestBody(required=false) EmbyConnectionDraft draft) { return emby.test(draft); }

    public record SyncRequest(String libraryId,String embyUrl,String embyApiKey,List<String> libraryIds,List<UpgradeSettings.PathMapping> embyMappings) {
        public SyncRequest {
            libraryIds=libraryIds==null?null:List.copyOf(libraryIds);
            embyMappings=embyMappings==null?null:List.copyOf(embyMappings);
        }
        boolean hasDraft() { return embyUrl!=null||embyApiKey!=null||libraryIds!=null||embyMappings!=null; }
        EmbyConnectionDraft draft() { return new EmbyConnectionDraft(embyUrl,embyApiKey,libraryIds,embyMappings); }
        @Override public String toString() { return "SyncRequest[libraryId="+libraryId+"]"; }
    }
    @Auth @PostMapping("/emby/sync") @ResponseStatus(HttpStatus.ACCEPTED)
    public Object sync(@RequestBody SyncRequest request) {
        if(!request.hasDraft()) return scheduler.enqueue("EMBY",request.libraryId());
        String library=request.libraryId();
        if(library==null&&request.libraryIds()!=null&&request.libraryIds().size()==1) library=request.libraryIds().get(0);
        if(library==null||library.isBlank()) throw new IllegalArgumentException("请选择要索引的媒体库");
        return Map.of("libraryId",library,"complete",emby.syncWithDraft(library,request.draft()));
    }
    @Auth @PostMapping("/ai/test") public Object aiTest(@RequestBody(required=false) AiConnectionDraft draft) {
        return probe(() -> ai.test(draft));
    }
    @Auth @GetMapping("/ai/models") public Object savedModels() { return models(null); }
    @Auth @PostMapping("/ai/models") public Object models(@RequestBody(required=false) AiConnectionDraft draft) {
        return probe(() -> ai.models(draft));
    }

    private Object probe(java.util.function.Supplier<com.google.gson.JsonObject> operation) {
        try { return operation.get(); }
        catch (UpgradeHttp.SourceFailure failure) {
            String code = failure.getMessage();
            String message = switch (code) {
                case "UPSTREAM_HTTP_401", "UPSTREAM_HTTP_403" -> "AI 服务拒绝访问，请检查 API Key 和模型权限";
                case "UPSTREAM_HTTP_402" -> "AI 服务余额不足，请检查该密钥所属账户";
                case "UPSTREAM_HTTP_404" -> "AI 接口或模型不存在，请检查 API 地址和模型 ID";
                case "UPSTREAM_HTTP_400", "UPSTREAM_HTTP_422" -> "AI 服务拒绝请求，请检查模型 ID 和 JSON 输出支持";
                case "UPSTREAM_HTTP_429" -> "AI 服务限流或配额不足，请检查配额后重试";
                case "AI_DAILY_BUDGET_EXHAUSTED" -> "今日 AI 预算已用尽，请检查已保存的请求和 token 上限";
                case "HTTP_CONCURRENCY_LIMIT", "HTTP_SOURCE_CONCURRENCY_LIMIT", "AI_CONCURRENCY_LIMIT" -> "当前并发请求已达上限，请稍后再试";
                case "AI_INVALID_MODEL_LIST" -> "服务未返回有效模型列表，可手工输入模型 ID";
                case "AI_EMPTY_RESPONSE" -> "模型返回空内容，请重试或选择支持 JSON 输出的模型";
                case "AI_TRUNCATED_RESPONSE" -> "模型输出未完整结束，请检查模型的 JSON 输出支持";
                case "AI_INVALID_JSON", "AI_SELF_TEST_FAILED", "AI_OUTPUT_TOO_LARGE" -> "模型未返回自检要求的 JSON 对象，请检查模型的结构化输出能力";
                default -> "无法完成 AI 请求，请检查服务地址、网络与服务状态（" + code + "）";
            };
            HttpStatus status = code.equals("AI_DAILY_BUDGET_EXHAUSTED") || code.endsWith("CONCURRENCY_LIMIT")
                    ? HttpStatus.TOO_MANY_REQUESTS : HttpStatus.BAD_GATEWAY;
            throw new ApiProblemException(status, code, message, null, Map.of("retryable", failure.retryable()));
        }
    }
}
