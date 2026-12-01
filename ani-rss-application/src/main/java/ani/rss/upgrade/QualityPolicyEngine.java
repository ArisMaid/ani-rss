package ani.rss.upgrade;

import ani.rss.upgrade.UpgradeModels.Release;
import lombok.Data;
import org.springframework.stereotype.Service;
import java.util.*;

@Service
public class QualityPolicyEngine {
    public enum Dimension { SUBTITLES, GROUP, RESOLUTION, SOURCE, PACKAGING, CODEC, CORRECTION }
    public enum Verdict { UPGRADE, NOT_BETTER, REJECTED, WAITING_EVIDENCE, IDENTITY_CONFLICT }
    @Data public static class Policy {
        private String id;
        private String name = "默认质量规则";
        private long revision = 1;
        private List<Dimension> dimensions = new ArrayList<>(List.of(Dimension.SUBTITLES,Dimension.GROUP,Dimension.SOURCE,Dimension.RESOLUTION,Dimension.CORRECTION));
        private List<String> subtitles = new ArrayList<>(List.of("CHS+CHT+JPN","CHS+JPN","CHS+CHT","CHS","CHT+JPN","CHT"));
        private List<String> groups = new ArrayList<>();
        private Map<String,String> groupAliases = new LinkedHashMap<>();
        private List<Integer> resolutions = new ArrayList<>(List.of(2160,1080,720,480));
        private List<String> sources = new ArrayList<>(List.of("BD","WEB","TV","DVD"));
        private List<String> packaging = new ArrayList<>(List.of("SOFT","EXTERNAL","HARD"));
        private List<String> codecs = new ArrayList<>(List.of("AV1","HEVC","AVC"));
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

    public void validate(Policy p) {
        if (p == null || p.getName() == null || p.getName().isBlank() || p.getName().length()>120
                || p.getDimensions() == null || p.getDimensions().isEmpty()
                || new HashSet<>(p.getDimensions()).size()!=p.getDimensions().size()
                || p.getMinimumResolution()<0 || p.getMinimumResolution()>16384)
            throw new IllegalArgumentException("质量规则名称、维度或最低分辨率无效");
        for (List<?> list : List.of(p.getSubtitles(),p.getGroups(),p.getResolutions(),p.getSources(),p.getPackaging(),p.getCodecs()))
            if (list.size()>200 || list.stream().anyMatch(Objects::isNull) || new HashSet<>(list).size()!=list.size())
                throw new IllegalArgumentException("规则排序列表重复或过长");
        if (p.getGroupAliases().size()>500) throw new IllegalArgumentException("字幕组别名过多");
        if(p.getGroupAliases().entrySet().stream().anyMatch(e->e.getKey()==null||e.getValue()==null||e.getKey().isBlank()||e.getValue().isBlank()))
            throw new IllegalArgumentException("字幕组别名与标准名称不能为空");
    }

    public Decision evaluate(Policy p, Release candidate, Release current) {
        return evaluate(p,candidate,current,null,false);
    }

    /** Compare quality on an overlapping chapter. Commit checks coverage of the entire old file separately. */
    public Decision evaluateOverlap(Policy p,Release candidate,Release current) {
        String chapter=current.getEpisodes().stream().filter(candidate.getEpisodes()::contains).findFirst().orElse(null);
        return evaluate(p,candidate,current,chapter,false);
    }

    /** Discovery can defer an unknown container. Known evidence always participates. */
    public Decision discover(Policy p,Release candidate,Release current,String chapter) {
        return evaluate(p,candidate,current,chapter,true);
    }

    private Decision evaluate(Policy p,Release candidate,Release current,String chapter,boolean discovery) {
        validate(p);
        List<String> why = new ArrayList<>();
        if(candidate!=null&&candidate.getEvidence().stream().anyMatch(e->"SOURCE_IDENTITY_REJECTED".equals(e.getSource())))
            return decision(Verdict.IDENTITY_CONFLICT,"SOURCE_IDENTITY_REJECTED","identity",why,"来源标题指向其他作品，不能以英文片段的同名匹配创建下载");
        if(candidate!=null&&candidate.getEvidence().stream().anyMatch(e->"SOURCE_SEASON_CONFLICT".equals(e.getSource())))
            return decision(Verdict.IDENTITY_CONFLICT,"SOURCE_SEASON_CONFLICT","identity",why,"发布季号与作品季号不一致，保留记录并继续其他发布");
        if(candidate!=null&&candidate.getEvidence().stream().anyMatch(e->"CHAPTER_IDENTITY_UNRESOLVED".equals(e.getSource())))
            return decision(Verdict.WAITING_EVIDENCE,"CHAPTER_IDENTITY_UNRESOLVED","identity",why,"发布章节与作品章节资料尚未对应，继续补证");
        if (candidate == null || candidate.getSubjectId()==null || candidate.getEpisodes().isEmpty())
            return decision(Verdict.WAITING_EVIDENCE,"CHAPTER_IDENTITY_MISSING","identity",why,"需要作品与章节覆盖证据");
        if (current != null && (!UpgradeScheduler.sameChapter(candidate,current)
                || !(chapter==null?candidate.getEpisodes().containsAll(current.getEpisodes()):candidate.getEpisodes().contains(chapter)&&current.getEpisodes().contains(chapter))))
            return decision(Verdict.IDENTITY_CONFLICT,"COVERAGE_IDENTITY_CONFLICT","identity",why,"作品、季、章节类型或多集覆盖不一致");
        Condition hard = conditions(p,candidate,why,discovery);
        if (hard==Condition.NO) return new Decision(Verdict.REJECTED,"HARD_CONDITION_FAILED","hardConditions",why);
        if (hard==Condition.UNKNOWN) return new Decision(Verdict.WAITING_EVIDENCE,"HARD_CONDITION_UNKNOWN","hardConditions",why);
        if (current==null) return decision(Verdict.UPGRADE,"FIRST_DOWNLOAD","coverage",why,"缺少已有版本，候选满足全部硬条件");
        if (conditions(p,current,new ArrayList<>(),discovery)==Condition.NO)
            return decision(Verdict.UPGRADE,"REPAIR_HARD_CONDITION","hardConditions",why,"已有版本违反硬条件，新版本满足，执行修复升级");
        for (Dimension d:p.getDimensions()) {
            if (d==Dimension.GROUP && p.getGroups().isEmpty()) continue;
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
        return decision(Verdict.NOT_BETTER,"SAME_QUALITY","",why,"所有参与维度同级，保留已有版本");
    }

    private static Decision decision(Verdict v,String code,String field,List<String> why,String text) {
        why.add(text); return new Decision(v,code,field,List.copyOf(why));
    }
    private Condition conditions(Policy p,Release r,List<String> why,boolean discovery) {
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
        if(conditions(policy,version,new ArrayList<>(),false)==Condition.NO) return false;
        for(Dimension dimension:policy.getDimensions()) {
            boolean ordered=switch(dimension) {
                case SUBTITLES -> !policy.getSubtitles().isEmpty();
                case GROUP -> !policy.getGroups().isEmpty();
                case RESOLUTION -> !policy.getResolutions().isEmpty();
                case SOURCE -> !policy.getSources().isEmpty();
                case PACKAGING -> !policy.getPackaging().isEmpty();
                case CODEC -> !policy.getCodecs().isEmpty();
                case CORRECTION -> true;
            };
            if(ordered) return dimension!=Dimension.CORRECTION&&rank(policy,dimension,version).worst()==bestRank(policy,dimension);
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
            var ordered=policy.getGroups();
            Set<String> blocked=canonicalGroups(policy,policy.getBlockedGroups());
            for(int i=0;i<ordered.size();i++) {
                Set<String> groups=canonicalGroups(policy,List.of(ordered.get(i)));
                if(Collections.disjoint(groups,blocked)) return i;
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
        };
    }

    private boolean preferred(Policy p,Dimension dimension,Release r) {
        int size=switch(dimension) {
            case RESOLUTION -> p.getResolutions().size();
            case SUBTITLES -> p.getSubtitles().size();
            case GROUP -> p.getGroups().size();
            case SOURCE -> p.getSources().size();
            case PACKAGING -> p.getPackaging().size();
            case CODEC -> p.getCodecs().size();
            case CORRECTION -> -1;
        };
        return rank(p,dimension,r).best<size;
    }

    private Interval rank(Policy p,Dimension d,Release r) {
        return switch(d) {
            case RESOLUTION -> index(p.getResolutions(),r.getResolution());
            case SUBTITLES -> subtitleRank(p,r);
            case GROUP -> {
                Set<String> groups=canonicalGroups(p,r);
                String joint=String.join(" & ",groups);
                List<String> order=p.getGroups().stream().map(g->FansubNames.entry(g,p.getGroupAliases())).toList();
                if(order.contains(joint)) yield index(order,joint);
                if(groups.isEmpty()) yield new Interval(0,p.getGroups().size());
                int best=groups.stream().mapToInt(g->order.contains(g)?order.indexOf(g):order.size()).min().orElse(order.size());
                yield new Interval(best,best);
            }
            case SOURCE -> index(p.getSources(),r.getSourceType());
            case PACKAGING -> index(p.getPackaging(),r.getSubtitlePackaging());
            case CODEC -> index(p.getCodecs(),r.getCodec());
            case CORRECTION -> r.getCorrection()==null ? new Interval(-100,0):new Interval(-r.getCorrection(),-r.getCorrection());
        };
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
