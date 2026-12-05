package ani.rss.upgrade;

import ani.rss.upgrade.UpgradeModels.Release;
import lombok.Data;
import org.springframework.stereotype.Service;
import java.util.*;
import java.util.regex.Pattern;

@Service
public class QualityPolicyEngine {
    public enum Dimension { SUBTITLES, GROUP, RESOLUTION, SOURCE, PACKAGING, CODEC, CORRECTION, SUBTITLE_FORMAT, BIT_DEPTH, HDR, AUDIO }
    public enum Verdict { UPGRADE, NOT_BETTER, REJECTED, WAITING_EVIDENCE, IDENTITY_CONFLICT }
    @Data public static class Policy {
        private String id;
        private String name = "默认质量规则";
        private long revision = 1;
        private List<Dimension> dimensions = new ArrayList<>(List.of(Dimension.SUBTITLES,Dimension.GROUP,Dimension.SOURCE,Dimension.RESOLUTION,Dimension.CORRECTION));
        private List<String> subtitles = new ArrayList<>(List.of("CHS+CHT+JPN","CHS+JPN","CHS+CHT","CHS","CHT+JPN","CHT"));
        private List<String> groups = new ArrayList<>();
        private List<List<String>> groupTiers = new ArrayList<>();
        private Map<String,String> groupAliases = new LinkedHashMap<>();
        private List<Integer> resolutions = new ArrayList<>(List.of(2160,1080,720,480));
        private List<String> sources = new ArrayList<>(List.of("BD","WEB","TV","DVD"));
        private List<String> packaging = new ArrayList<>(List.of("SOFT","EXTERNAL","HARD"));
        private List<String> codecs = new ArrayList<>(List.of("AV1","HEVC","AVC"));
        private List<String> subtitleFormats = new ArrayList<>(List.of("ASS","SRT","PGS"));
        private List<String> bitDepths = new ArrayList<>(List.of("10BIT","8BIT"));
        private List<String> hdrFormats = new ArrayList<>(List.of("DV","HDR10+","HDR10","SDR"));
        private List<String> audioCodecs = new ArrayList<>(List.of("FLAC","OPUS","AAC","AC3"));
        private List<String> includeKeywords = new ArrayList<>();
        private List<String> excludeKeywords = new ArrayList<>();
        private Integer minEpisodeSizeMb;
        private Integer maxEpisodeSizeMb;
        private String batchPreference = "ANY";
        private int minimumResolution = 720;
        private boolean requireChinese = true;
        private Set<String> requiredLanguages = new TreeSet<>();
        private boolean requireBilingual;
        private Set<String> allowedGroups = new TreeSet<>();
        private Set<String> blockedGroups = new TreeSet<>();
        private Set<String> containers = new TreeSet<>(List.of("mkv","mp4","avi","webm","ts"));
    }
    public record Decision(Verdict verdict, String reasonCode, String decisiveField, List<String> explanation) {
        public Decision { explanation=List.copyOf(explanation); }
    }
    private enum Condition { YES, NO, UNKNOWN }
    private record Interval(int best, int worst) {}
    private record Keywords(List<Pattern> include, List<Pattern> exclude) {}

    public void validate(Policy p) {
        validateConditions(p);
    }

    private Keywords validateConditions(Policy p) {
        if (p == null || p.getName() == null || p.getName().isBlank() || p.getName().length()>120
                || p.getDimensions() == null || p.getDimensions().isEmpty()
                || p.getDimensions().stream().anyMatch(Objects::isNull)
                || new HashSet<>(p.getDimensions()).size()!=p.getDimensions().size()
                || p.getMinimumResolution()<0 || p.getMinimumResolution()>16384)
            throw new IllegalArgumentException("质量规则名称、维度或最低分辨率无效");
        for (Dimension dimension : Dimension.values()) {
            List<?> list=order(p,dimension);
            if (list==null || list.size()>200 || list.stream().anyMatch(Objects::isNull) || new HashSet<>(list).size()!=list.size())
                throw new IllegalArgumentException("规则排序列表重复或过长");
        }
        if (p.getGroups()==null || p.getGroupAliases()==null || p.getGroupAliases().size()>500)
            throw new IllegalArgumentException("字幕组排序或别名无效");
        if(p.getGroupAliases().entrySet().stream().anyMatch(e->e.getKey()==null||e.getValue()==null||e.getKey().isBlank()||e.getValue().isBlank()))
            throw new IllegalArgumentException("字幕组别名与标准名称不能为空");
        if(p.getAllowedGroups()==null || p.getBlockedGroups()==null || p.getRequiredLanguages()==null || p.getContainers()==null
                || p.getAllowedGroups().stream().anyMatch(Objects::isNull) || p.getBlockedGroups().stream().anyMatch(Objects::isNull))
            throw new IllegalArgumentException("质量规则硬条件列表无效");
        var tiers=p.getGroupTiers();
        if(tiers!=null && (tiers.size()>50 || tiers.stream().anyMatch(t->t==null||t.isEmpty())
                || tiers.stream().mapToLong(List::size).sum()>200
                || tiers.stream().flatMap(List::stream).anyMatch(g->g==null||g.isBlank())))
            throw new IllegalArgumentException("字幕组梯队无效或超过数量限制");
        if(!Set.of("ANY","SINGLE_ONLY","PREFER_SINGLE","PREFER_BATCH").contains(batchPreference(p)))
            throw new IllegalArgumentException("合集偏好无效");
        if(sizeLimit(p.getMaxEpisodeSizeMb())>0 && sizeLimit(p.getMinEpisodeSizeMb())>sizeLimit(p.getMaxEpisodeSizeMb()))
            throw new IllegalArgumentException("单集体积下限不能超过上限");
        return new Keywords(keywordPatterns(p.getIncludeKeywords()),keywordPatterns(p.getExcludeKeywords()));
    }

    private static List<Pattern> keywordPatterns(List<String> rules) {
        if(rules==null || rules.size()>50 || rules.stream().anyMatch(s->s==null||s.isBlank()||s.length()>120))
            throw new IllegalArgumentException("关键词规则为空或超出长度、数量限制");
        return rules.stream().map(rule -> {
            boolean regex=rule.length()>=2 && rule.startsWith("/") && rule.endsWith("/");
            String expression=regex?rule.substring(1,rule.length()-1):Pattern.quote(rule);
            return Pattern.compile(expression,Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);
        }).toList();
    }

    private static String batchPreference(Policy p) {
        String preference=p.getBatchPreference();
        return preference==null||preference.isBlank()?"ANY":preference;
    }

    private static int sizeLimit(Integer mb) {
        return mb==null?0:Math.max(0,mb);
    }

    public Decision evaluate(Policy p, Release candidate, Release current) {
        return evaluate(p,candidate,current,null,false,false);
    }

    /** Compare title samples independently of chapter identity, keeping the parsed batch size. */
    public Decision evaluateSimulation(Policy p,Release candidate,Release current) {
        return evaluate(p,candidate,current,null,false,true);
    }

    /** Compare quality on an overlapping chapter. Commit checks coverage of the entire old file separately. */
    public Decision evaluateOverlap(Policy p,Release candidate,Release current) {
        String chapter=current.getEpisodes().stream().filter(candidate.getEpisodes()::contains).findFirst().orElse(null);
        return evaluate(p,candidate,current,chapter,false,false);
    }

    /** Discovery can defer an unknown container. Known evidence always participates. */
    public Decision discover(Policy p,Release candidate,Release current,String chapter) {
        return evaluate(p,candidate,current,chapter,true,false);
    }

    private Decision evaluate(Policy p,Release candidate,Release current,String chapter,boolean discovery,boolean simulation) {
        Keywords keywords=validateConditions(p);
        List<String> why = new ArrayList<>();
        if(candidate!=null&&candidate.getEvidence().stream().anyMatch(e->"SOURCE_IDENTITY_REJECTED".equals(e.getSource())))
            return decision(Verdict.IDENTITY_CONFLICT,"SOURCE_IDENTITY_REJECTED","identity",why,"来源标题指向其他作品，不能以英文片段的同名匹配创建下载");
        if(candidate!=null&&candidate.getEvidence().stream().anyMatch(e->"SOURCE_SEASON_CONFLICT".equals(e.getSource())))
            return decision(Verdict.IDENTITY_CONFLICT,"SOURCE_SEASON_CONFLICT","identity",why,"发布季号与作品季号不一致，保留记录并继续其他发布");
        if(candidate!=null&&candidate.getEvidence().stream().anyMatch(e->"CHAPTER_IDENTITY_UNRESOLVED".equals(e.getSource())))
            return decision(Verdict.WAITING_EVIDENCE,"CHAPTER_IDENTITY_UNRESOLVED","identity",why,"发布章节与作品章节资料尚未对应，继续补证");
        if (candidate == null || candidate.getSubjectId()==null || candidate.getEpisodes().isEmpty())
            return decision(Verdict.WAITING_EVIDENCE,"CHAPTER_IDENTITY_MISSING","identity",why,"需要作品与章节覆盖证据");
        if (!simulation && current != null && (!UpgradeScheduler.sameChapter(candidate,current)
                || !(chapter==null?candidate.getEpisodes().containsAll(current.getEpisodes()):candidate.getEpisodes().contains(chapter)&&current.getEpisodes().contains(chapter))))
            return decision(Verdict.IDENTITY_CONFLICT,"COVERAGE_IDENTITY_CONFLICT","identity",why,"作品、季、章节类型或多集覆盖不一致");
        Condition hard = conditions(p,candidate,why,discovery,keywords);
        if (hard==Condition.NO) return new Decision(Verdict.REJECTED,"HARD_CONDITION_FAILED","hardConditions",why);
        if (hard==Condition.UNKNOWN) return new Decision(Verdict.WAITING_EVIDENCE,"HARD_CONDITION_UNKNOWN","hardConditions",why);
        if (current==null) return decision(Verdict.UPGRADE,"FIRST_DOWNLOAD","coverage",why,"缺少已有版本，候选满足全部硬条件");
        if (conditions(p,current,new ArrayList<>(),discovery,keywords)==Condition.NO)
            return decision(Verdict.UPGRADE,"REPAIR_HARD_CONDITION","hardConditions",why,"已有版本违反硬条件，新版本满足，执行修复升级");
        for (Dimension d:p.getDimensions()) {
            if (d!=Dimension.CORRECTION && order(p,d).isEmpty()) continue;
            boolean nextKnown=known(p,d,candidate), oldKnown=known(p,d,current);
            if(!nextKnown&&!oldKnown) {
                why.add(d+" 双方未知，继续比较下一维度");
                continue;
            }
            if(!oldKnown) {
                if(preferred(p,d,candidate)) return decision(Verdict.UPGRADE,"KNOWN_BETTER_THAN_UNKNOWN",d.name(),why,d+" 新版命中优选，旧版未知");
                continue;
            }
            if(!nextKnown) {
                if(preferred(p,d,current)) return decision(Verdict.NOT_BETTER,"CANDIDATE_UNKNOWN_LOWER",d.name(),why,d+" 旧版命中优选，新版未知");
                continue;
            }
            Interval next=rank(p,d,candidate), old=rank(p,d,current);
            if (next.worst<old.best)
                return decision(Verdict.UPGRADE,"PRIORITY_IMPROVED",d.name(),why,d+" 优先级改善");
            if (next.best>old.worst)
                return decision(Verdict.NOT_BETTER,"PRIORITY_LOWER",d.name(),why,d+" 低于已有版本");
            why.add(d+" 同级");
        }
        String batch=batchPreference(p);
        if (candidate.getEpisodes().size()>1 != (current.getEpisodes().size()>1)
                && ("PREFER_BATCH".equals(batch)||"PREFER_SINGLE".equals(batch))) {
            boolean better=(candidate.getEpisodes().size()>1)=="PREFER_BATCH".equals(batch);
            return decision(better?Verdict.UPGRADE:Verdict.NOT_BETTER,better?"PRIORITY_IMPROVED":"PRIORITY_LOWER",
                    "batchPreference",why,better?"新版符合合集偏好":"已有版本更符合集合偏好");
        }
        return decision(Verdict.NOT_BETTER,"SAME_QUALITY","",why,"所有参与维度同级，保留已有版本");
    }

    private static Decision decision(Verdict v,String code,String field,List<String> why,String text) {
        why.add(text); return new Decision(v,code,field,List.copyOf(why));
    }
    private Condition conditions(Policy p,Release r,List<String> why,boolean discovery,Keywords keywords) {
        String title=Objects.toString(r.getTitle(),"");
        if (!keywords.include().isEmpty() && keywords.include().stream().noneMatch(rule->rule.matcher(title).find())) {
            why.add("标题未命中包含关键词"); return Condition.NO;
        }
        if (keywords.exclude().stream().anyMatch(rule->rule.matcher(title).find())) {
            why.add("标题命中排除关键词"); return Condition.NO;
        }
        int episodeCount=r.getEpisodes().size();
        if (episodeCount>1 && "SINGLE_ONLY".equals(batchPreference(p))) {
            why.add("规则仅接受单集"); return Condition.NO;
        }
        if (r.getExpectedBytes()>0 && episodeCount>0) {
            double perEpisodeMb=r.getExpectedBytes()/(double) episodeCount/(1024.0*1024.0);
            int max=sizeLimit(p.getMaxEpisodeSizeMb());
            if (perEpisodeMb<sizeLimit(p.getMinEpisodeSizeMb()) || max>0 && perEpisodeMb>max) {
                why.add("单集体积超出规则范围"); return Condition.NO;
            }
        }
        boolean unknown=false;
        if (r.getResolution()==null) { if(p.getMinimumResolution()>0) { why.add("最低分辨率证据缺失"); unknown=true; } }
        else if(r.getResolution()<p.getMinimumResolution()) { why.add("低于最低 "+p.getMinimumResolution()+"p"); return Condition.NO; }
        if (p.isRequireChinese() && Collections.disjoint(r.getLanguages(),Set.of("CHS","CHT","ZHO"))) {
            if(r.getLanguages().isEmpty()) { why.add("中文字幕能力未知，日语音轨不能作为日文字幕"); unknown=true; }
            else { why.add("没有中文字幕"); return Condition.NO; }
        }
        if (!r.getLanguages().containsAll(p.getRequiredLanguages())) {
            Set<String> missing=new HashSet<>(p.getRequiredLanguages()); missing.removeAll(r.getLanguages());
            if(r.getLanguages().isEmpty() || r.getLanguages().contains("ZHO")&&Set.of("CHS","CHT").containsAll(missing)) { why.add("必须语言或中文脚本能力未知"); unknown=true; }
            else { why.add("缺少必须字幕语言 "+p.getRequiredLanguages()); return Condition.NO; }
        }
        if (p.isRequireBilingual() && !"BILINGUAL".equals(r.getSubtitleLayout())) {
            if(r.getSubtitleLayout()==null) { why.add("双语同屏未知"); unknown=true; }
            else { why.add("未提供双语同屏"); return Condition.NO; }
        }
        Set<String> groups=canonicalGroups(p,r);
        Set<String> blocked=canonicalGroups(p,p.getBlockedGroups()), allowed=canonicalGroups(p,p.getAllowedGroups());
        if(groups.stream().anyMatch(blocked::contains)) { why.add("字幕组在黑名单"); return Condition.NO; }
        if(!allowed.isEmpty() && groups.stream().noneMatch(allowed::contains)) {
            if(groups.isEmpty()) { why.add("必须字幕组未知"); unknown=true; }
            else { why.add("字幕组不在允许列表"); return Condition.NO; }
        }
        if(!p.getContainers().isEmpty()&&(!discovery||r.getContainer()!=null)) {
            if(r.getContainer()==null) { why.add("容器尚未确认"); unknown=true; }
            else if(!p.getContainers().contains(r.getContainer().toLowerCase(Locale.ROOT))) { why.add("不支持的资源格式"); return Condition.NO; }
        }
        return unknown?Condition.UNKNOWN:Condition.YES;
    }
    boolean atTopQuality(Policy policy,Release version) {
        if(conditions(policy,version,new ArrayList<>(),false,validateConditions(policy))!=Condition.YES) return false;
        for(Dimension dimension:policy.getDimensions()) {
            if(dimension!=Dimension.CORRECTION && !order(policy,dimension).isEmpty()
                    && (!known(policy,dimension,version)||rank(policy,dimension,version).worst()!=bestRank(policy,dimension)))
                return false;
        }
        return true;
    }

    private int bestRank(Policy policy,Dimension dimension) {
        if(dimension==Dimension.RESOLUTION) {
            var ordered=policy.getResolutions();
            for(int i=0;i<ordered.size();i++) if(ordered.get(i)>=policy.getMinimumResolution()) return i;
            return ordered.size();
        }
        if(dimension==Dimension.GROUP) {
            var ordered=groupOrder(policy);
            Set<String> blocked=canonicalGroups(policy,policy.getBlockedGroups());
            for(int i=0;i<ordered.size();i++) {
                if(ordered.get(i).stream().anyMatch(g->Collections.disjoint(canonicalGroups(policy,List.of(g)),blocked))) return i;
            }
            return ordered.size();
        }
        return 0;
    }

    private boolean known(Policy p,Dimension dimension,Release r) {
        return switch(dimension) {
            case RESOLUTION -> r.getResolution()!=null;
            case SUBTITLES -> !r.getLanguages().isEmpty()&&!r.getLanguages().contains("ZHO");
            case GROUP -> !canonicalGroups(p,r).isEmpty();
            case SOURCE -> r.getSourceType()!=null;
            case PACKAGING -> r.getSubtitlePackaging()!=null;
            case CODEC -> r.getCodec()!=null;
            case CORRECTION -> r.getCorrection()!=null;
            case SUBTITLE_FORMAT -> r.getSubtitleFormat()!=null;
            case BIT_DEPTH -> r.getBitDepth()!=null;
            case HDR -> r.getHdr()!=null;
            case AUDIO -> r.getAudioCodec()!=null;
        };
    }

    private boolean preferred(Policy p,Dimension dimension,Release r) {
        return rank(p,dimension,r).best<(dimension==Dimension.CORRECTION?-1:order(p,dimension).size());
    }

    private static List<?> order(Policy p,Dimension dimension) {
        return switch(dimension) {
            case RESOLUTION -> p.getResolutions();
            case SUBTITLES -> p.getSubtitles();
            case GROUP -> hasTiers(p)?p.getGroupTiers():p.getGroups();
            case SOURCE -> p.getSources();
            case PACKAGING -> p.getPackaging();
            case CODEC -> p.getCodecs();
            case CORRECTION -> List.of();
            case SUBTITLE_FORMAT -> p.getSubtitleFormats();
            case BIT_DEPTH -> p.getBitDepths();
            case HDR -> p.getHdrFormats();
            case AUDIO -> p.getAudioCodecs();
        };
    }

    private static boolean hasTiers(Policy p) {
        return p.getGroupTiers()!=null && !p.getGroupTiers().isEmpty();
    }

    private static List<List<String>> groupOrder(Policy p) {
        return hasTiers(p)?p.getGroupTiers():p.getGroups().stream().map(List::of).toList();
    }

    private Interval rank(Policy p,Dimension d,Release r) {
        return switch(d) {
            case RESOLUTION -> index(p.getResolutions(),r.getResolution());
            case SUBTITLES -> subtitleRank(p,r);
            case GROUP -> groupRank(p,r);
            case SOURCE -> index(p.getSources(),r.getSourceType());
            case PACKAGING -> index(p.getPackaging(),r.getSubtitlePackaging());
            case CODEC -> index(p.getCodecs(),r.getCodec());
            case CORRECTION -> r.getCorrection()==null ? new Interval(-100,0):new Interval(-r.getCorrection(),-r.getCorrection());
            case SUBTITLE_FORMAT -> index(p.getSubtitleFormats(),r.getSubtitleFormat());
            case BIT_DEPTH -> index(p.getBitDepths(),r.getBitDepth());
            case HDR -> index(p.getHdrFormats(),r.getHdr());
            case AUDIO -> index(p.getAudioCodecs(),r.getAudioCodec());
        };
    }

    private Interval groupRank(Policy p,Release r) {
        Set<String> groups=canonicalGroups(p,r);
        List<List<String>> order=groupOrder(p);
        if(groups.isEmpty()) return new Interval(0,order.size());
        String joint=String.join(" & ",groups);
        int best=order.size();
        for(int i=0;i<order.size();i++) {
            for(String group:order.get(i)) {
                String entry=FansubNames.entry(group,p.getGroupAliases());
                if(entry.equals(joint)) {
                    int jointRank=hasTiers(p)?Math.min(i,best):i;
                    return new Interval(jointRank,jointRank);
                }
                if(groups.contains(entry)) best=Math.min(best,i);
            }
        }
        return new Interval(best,best);
    }
    private Interval subtitleRank(Policy p,Release r) {
        if(!r.getLanguages().contains("ZHO")) return index(p.getSubtitles(),r.getLanguages().isEmpty()?null:String.join("+",new TreeSet<>(r.getLanguages())));
        int best=p.getSubtitles().size(),worst=0;
        for(Set<String> scripts:List.of(Set.of("CHS"),Set.of("CHT"),Set.of("CHS","CHT"))) {
            Set<String> languages=new TreeSet<>(r.getLanguages()); languages.remove("ZHO"); languages.addAll(scripts);
            Interval rank=index(p.getSubtitles(),String.join("+",languages)); best=Math.min(best,rank.best); worst=Math.max(worst,rank.worst);
        }
        return new Interval(best,worst);
    }
    private Set<String> canonicalGroups(Policy p,Release r) {
        return canonicalGroups(p,r.getGroups());
    }
    private Set<String> canonicalGroups(Policy p,Collection<String> names) {
        Set<String> groups=new TreeSet<>();
        for(String g:names) for(String part:FansubNames.split(g)) groups.add(FansubNames.canonical(part,p.getGroupAliases()));
        return groups;
    }
    private static <T> Interval index(List<T> list,T value) {
        if(value==null) return new Interval(0,list.size());
        int index=list.indexOf(value); if(index<0) index=list.size(); return new Interval(index,index);
    }
}
