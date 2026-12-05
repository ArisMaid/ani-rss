package ani.rss.upgrade;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static ani.rss.upgrade.QualityPolicyEngine.Dimension.*;

/** Curated names and editable preferences, not a universal translation-quality ranking. */
public final class QualityPolicyPresets {
    private QualityPolicyPresets() {}
    private static final String EDITED="精校追更", FAST="极速追更", ARCHIVE="BD收藏";
    public record Fansub(String name, List<String> aliases, String source, String category) {
        public Fansub { aliases=List.copyOf(aliases); }
        public Fansub(String name,List<String> aliases,String source) { this(name,aliases,source,EDITED); }
    }
    public record Preset(String id,String name,String description,QualityPolicyEngine.Policy policy,String category,List<String> tags) {
        public Preset { policy=UpgradeModels.snapshot(policy,QualityPolicyEngine.Policy.class); tags=List.copyOf(tags); }
        @Override public QualityPolicyEngine.Policy policy() { return UpgradeModels.snapshot(policy,QualityPolicyEngine.Policy.class); }
    }
    public record Catalog(String updatedAt,List<Fansub> groups,List<Preset> presets,String note) {
        public Catalog { groups=List.copyOf(groups); presets=List.copyOf(presets); }
    }
    public static Catalog catalog() {
        List<Fansub> groups=List.of(
                new Fansub("桜都字幕组",List.of("桜都","樱都","樱都字幕组","櫻都字幕組","桜都字幕組"),"https://mikanani.me/Home/PublishGroup/181"),
                new Fansub("绿茶字幕组",List.of("绿茶","綠茶","綠茶字幕組"),"https://mikanani.me/Home/PublishGroup/1009"),
                new Fansub("北宇治字幕组",List.of("北宇治","北宇治字幕組"),"https://mikanani.me/Home/PublishGroup/388"),
                new Fansub("悠哈璃羽字幕社",List.of("悠哈璃羽","悠哈璃羽字幕组","悠哈璃羽字幕組","UHA-WINGS"),"https://mikanani.me/Home/Bangumi/3799"),
                new Fansub("SweetSub",List.of(),"https://github.com/SweetSub/SweetSub"),
                new Fansub("LoliHouse",List.of(),"https://mikanani.me/Home/Bangumi/3953",FAST),
                new Fansub("喵萌奶茶屋",List.of("Nekomoe kissaten","NekomoeKissaten"),"https://github.com/Nekomoekissaten-SUB/Nekomoekissaten-Subs"),
                new Fansub("动漫国字幕组",List.of("动漫国","動漫國","動漫國字幕組","DMG"),"https://mikanani.me/Home/PublishGroup/18",FAST),
                new Fansub("幻樱字幕组",List.of("幻樱","幻櫻","幻櫻字幕組"),"https://mikanani.me/Home/PublishGroup/20",FAST),
                new Fansub("云光字幕组",List.of("云光","雲光","雲光字幕組"),"https://mikanani.me/Home/PublishGroup/217",FAST),
                new Fansub("诸神字幕组",List.of("诸神","諸神","諸神字幕組","Kamigami","诸神kamigami字幕组"),"https://subs.kamigami.org/"),
                new Fansub("霜庭云花",List.of("霜庭雲花"),"https://mikanani.me/Home/PublishGroup/346"),
                new Fansub("拨雪寻春",List.of("撥雪尋春","Haruhana","HaruhanaSub"),"https://github.com/HaruhanaSub/HaruhanaSub"),
                indexed("ANi",FAST,"ANi-Raws"),
                new Fansub("漫猫字幕组",List.of("漫猫","漫貓","漫貓字幕組","COMICAT"),"https://mikanani.me/Home/PublishGroup/73"),
                indexed("星空字幕组",EDITED,"星空","星空字幕組"),
                indexed("澄空学园",EDITED,"澄空","澄空學園","SumiSora"),
                indexed("千夏字幕组",EDITED,"千夏","千夏字幕組","Airota"),
                indexed("雪飘工作室",EDITED,"雪飘","雪飄","雪飄工作室","FLsnow"),
                indexed("天月动漫画",EDITED,"天月","天月動漫畫","天月动漫&发布组","天月動漫&發佈組","Amatsuki"),
                indexed("极影字幕社",FAST,"极影","極影","極影字幕社","KTXP"),
                indexed("轻之国度",FAST,"轻国","輕國","輕之國度","LK"),
                indexed("豌豆字幕组",FAST,"豌豆","豌豆字幕組","BeanSub"),
                indexed("爱恋字幕社",FAST,"爱恋","愛戀","愛戀字幕社","KissSub"),
                new Fansub("织梦字幕组",List.of("织梦","織夢","織夢字幕組","ZMSUB","ZhimengSub"),"https://www.zmsub.top/"),
                indexed("白恋字幕组",EDITED,"白恋","白戀","白戀字幕組"),
                indexed("黑岩射手",EDITED,"黑岩射手字幕组","黑岩射手字幕組","黑岩射手吧字幕组","BRS"),
                indexed("Lilith-Raws",FAST,"Lilith Raws","LilithRaws"),
                indexed("VCB-Studio",ARCHIVE,"VCB","VCB Studio","VCBStudio"),
                indexed("ReinForce",ARCHIVE,"ReinForce-Raws"),
                indexed("Moozzi2",ARCHIVE,"Moozzi 2"),
                indexed("ANK-Raws",ARCHIVE,"ANK","ANK Raws","ANKRaws"),
                indexed("Billion Meta Lab",ARCHIVE,"BML","BillionMetaLab"),
                indexed("Snow-Raws",ARCHIVE,"Snow Raws","SnowRaws"));

        List<String> edited=List.of("桜都字幕组","北宇治字幕组","喵萌奶茶屋","千夏字幕组","澄空学园","诸神字幕组",
                "悠哈璃羽字幕社","绿茶字幕组","SweetSub","漫猫字幕组","星空字幕组","雪飘工作室","天月动漫画");
        List<String> fallback=List.of("LoliHouse","ANi","动漫国字幕组","幻樱字幕组","云光字幕组","霜庭云花",
                "拨雪寻春","极影字幕社","轻之国度","豌豆字幕组","爱恋字幕社","Lilith-Raws");
        List<String> archiveTier=new ArrayList<>(List.of("VCB-Studio","ReinForce","Moozzi2","ANK-Raws","Snow-Raws","Billion Meta Lab"));
        archiveTier.addAll(edited);
        List<Preset> presets=new ArrayList<>();

        var seasonal=policy(groups,1080,SUBTITLES,GROUP,SOURCE,RESOLUTION,CORRECTION);
        seasonal.setGroupTiers(List.of(edited,fallback));
        seasonal.setExcludeKeywords(List.of("60fps","机翻"));
        presets.add(preset("seasonal-balanced","当季追更 · 均衡默认","最低 1080p 并要求中文字幕，优先字幕能力和字幕组梯队。",seasonal,"追更推荐","1080p","中文字幕"));

        var fast=policy(groups,720,RESOLUTION,CORRECTION,GROUP,SUBTITLES);
        fast.setResolutions(List.of(1080,2160,720));
        fast.setGroupTiers(List.of(List.of("ANi","LoliHouse","喵萌奶茶屋","桜都字幕组")));
        presets.add(preset("fast-simulcast","极速尝鲜 · 追更优先","最低 720p 并要求中文字幕，优先 1080p 和修正版。",fast,"追更推荐","极速追更","720p+"));

        var archive=policy(groups,1080,SOURCE,PACKAGING,SUBTITLE_FORMAT,BIT_DEPTH,CODEC,GROUP,AUDIO);
        archive.setSources(List.of("BD","WEB"));
        archive.setCodecs(List.of("HEVC","AV1","AVC"));
        archive.setAudioCodecs(List.of("FLAC","OPUS","AAC"));
        archive.setExcludeKeywords(List.of("60fps","AI"));
        archive.setGroupTiers(List.of(archiveTier));
        presets.add(preset("archive-bd","高画质收藏 · BDRip 洗版","优先 BD、内封字幕和 10BIT，要求中文字幕。",archive,"收藏洗版","BD","内封","10BIT"));

        var bilingual=policy(groups,1080,SUBTITLES,PACKAGING,SUBTITLE_FORMAT,GROUP,SOURCE);
        bilingual.setRequiredLanguages(Set.of("CHS","JPN"));
        bilingual.setRequireBilingual(true);
        bilingual.setSubtitles(List.of("CHS+JPN","CHS+CHT+JPN"));
        bilingual.setPackaging(List.of("SOFT"));
        bilingual.setSubtitleFormats(List.of("ASS"));
        bilingual.setGroupTiers(List.of(edited));
        presets.add(preset("1080p-chs-jpn","简日双语 · 排版精校","要求简日同屏，优先内封 ASS 字幕。",bilingual,"字幕偏好","简日同屏","ASS"));

        var traditional=policy(groups,1080,SUBTITLES,GROUP,SOURCE,RESOLUTION);
        traditional.setRequiredLanguages(Set.of("CHT"));
        traditional.setSubtitles(List.of("CHT+JPN","CHT","CHS+CHT+JPN","CHS+CHT"));
        traditional.setGroupTiers(List.of(List.of("ANi","漫猫字幕组","星空字幕组","桜都字幕组","喵萌奶茶屋")));
        presets.add(preset("1080p-cht","繁体 / 巴哈追更","要求繁体字幕，优先繁日双语与常用追更组。",traditional,"字幕偏好","繁体","巴哈"));

        var hdr=policy(groups,1080,RESOLUTION,HDR,SOURCE,BIT_DEPTH,CODEC,AUDIO);
        hdr.setResolutions(List.of(2160,1080));
        hdr.setSources(List.of("BD","WEB"));
        hdr.setCodecs(List.of("HEVC","AV1","AVC"));
        hdr.setAudioCodecs(List.of("FLAC","OPUS","AAC"));
        presets.add(preset("4k-hdr-movie","4K HDR · 剧场版与高规格","优先 2160p、杜比视界和 BD，要求中文字幕。",hdr,"收藏洗版","4K","HDR"));

        var donghua=policy(groups,1080,RESOLUTION,SOURCE,CODEC,CORRECTION);
        donghua.setRequireChinese(false);
        donghua.setResolutions(List.of(2160,1080,720));
        donghua.setSources(List.of("WEB","BD"));
        donghua.setCodecs(List.of("HEVC","AV1","AVC"));
        donghua.setExcludeKeywords(List.of("60fps"));
        presets.add(preset("donghua-4k-web","国漫 · 4K WEB 专享","优先 2160p 和 WEB，允许标题省略中文字幕标签。",donghua,"专项场景","国漫","4K","WEB"));

        var compatible=policy(groups,720,CODEC,RESOLUTION,SUBTITLES,CORRECTION);
        compatible.setCodecs(List.of("AVC","HEVC","AV1"));
        compatible.setResolutions(List.of(1080,720,2160));
        compatible.setSubtitles(List.of("CHS","CHS+JPN","CHS+CHT","CHS+CHT+JPN"));
        compatible.setRequiredLanguages(Set.of("CHS"));
        compatible.setContainers(Set.of("mp4","mkv"));
        compatible.setMaxEpisodeSizeMb(1200);
        presets.add(preset("compatible-avc","精简省空间 · 兼容播放","优先 AVC，要求简体和 MP4/MKV，单集上限 1200 MB。",compatible,"专项场景","AVC","1200 MB"));

        return new Catalog("2026-12-06",groups,presets,"字幕组支持按名称和别名搜索。梯队内的组同级，联合发布可按最高梯队参与比较。");
    }

    private static Fansub indexed(String name,String category,String... aliases) {
        String search="https://mikanani.me/Home/Search?searchstr="+URLEncoder.encode(name,StandardCharsets.UTF_8);
        return new Fansub(name,List.of(aliases),search,category);
    }

    private static Preset preset(String id,String name,String description,QualityPolicyEngine.Policy policy,String category,String... tags) {
        policy.setName(name);
        return new Preset(id,name,description,policy,category,List.of(tags));
    }

    private static QualityPolicyEngine.Policy policy(List<Fansub> groups,int minimum,QualityPolicyEngine.Dimension... dimensions) {
        var p=new QualityPolicyEngine.Policy();
        p.setMinimumResolution(minimum);
        p.setDimensions(List.of(dimensions));
        Map<String,String> aliases=new LinkedHashMap<>();
        groups.forEach(group->group.aliases().forEach(alias->aliases.put(alias,group.name())));
        p.setGroupAliases(aliases); return p;
    }
}
