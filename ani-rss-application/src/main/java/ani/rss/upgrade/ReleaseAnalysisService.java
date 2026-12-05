package ani.rss.upgrade;

import ani.rss.upgrade.UpgradeModels.*;
import org.springframework.stereotype.Service;
import java.util.*;
import java.util.regex.*;

@Service
public class ReleaseAnalysisService {
    private static final Pattern SEASON_EP=Pattern.compile("(?i)S(\\d{1,3})[ ._-]*E(\\d{1,4}(?:\\.\\d+)?)(?:\\s*[-~–]\\s*(?:E)?(\\d{1,4}))?");
    private static final Pattern EPISODE=Pattern.compile("(?i)(?:[\\[【〖(（]\\s*|\\s-\\s*|\\bEP?\\s*|第)(\\d{1,4}(?:\\.\\d+)?)(?:\\s*[-~–]\\s*(\\d{1,4}))?(?:v[1-9]\\d?)?(?:fin|end)?(?:\\s*[\\]】〗)）集话話]|\\b(?![\\p{L}\\p{N}]))");
    private static final String BD="BDMV|REMUX|BDRIP|BLURAY|BLU-RAY|BD";
    private static final String WEB="WEB(?:RIP|[ ._-]?DL)?|Baha(?:mut)?|B-?Global|Bilibili|Crunchyroll|Netflix|AMZN|巴哈(?:姆特)?";
    private static final String TV="TVRIP|HDTV|AT-?X|Tokyo[ ._-]?MX|BS11";
    private static final String DVD="DVD(?:RIP)?";
    private static final String SIMPLIFIED="CHS|SC|GB";
    private static final String TRADITIONAL="CHT|TC|BIG5";
    private static final String JAPANESE="JPN|JAP|JP";
    private static final String CHINESE=SIMPLIFIED+"|"+TRADITIONAL;
    private static final String BILINGUAL_CN="[简簡]繁日|[简簡]日繁|[简簡]日|繁日";
    private static final String LANGUAGE_SEPARATOR="\\s*[+&_/\\-]\\s*";
    private static final String TAG_TOKEN=BD+"|"+WEB+"|"+TV+"|"+DVD+"|"+CHINESE+"|"+JAPANESE
            +"|"+BILINGUAL_CN+"|\\d{1,2}月新番|新番|TV|完[结結]|第[一二三四五六七八九十\\d]{1,3}季"
            +"|(?:19|20)\\d{2}年?|\\d{3,4}[pi]|\\d{3,4}[x×]\\d{3,4}|4K|\\d{1,2}[- ]?bit"
            +"|[简簡]繁|繁[简簡]|[简簡繁](?:[体體中字内內外]|字幕)?|中[字文]|MKV|MP4|HEVC|AVC|AV1|AAC|FLAC|ASS|SRT|PGS";
    private static final Pattern METADATA_TAG=Pattern.compile("(?i)(?:"+TAG_TOKEN+")(?:[\\s+&_/\\-]+(?:"+TAG_TOKEN+"))*");
    private static final Pattern CHS=Pattern.compile(token(SIMPLIFIED)+"|简体|簡體|简日|簡日|简繁|簡繁|繁简|繁簡|简中|簡中|简字|简内|简外");
    private static final Pattern CHT=Pattern.compile(token(TRADITIONAL+"|Baha(?:mut)?")+"|巴哈(?:姆特)?|繁体|繁體|繁日|简繁|簡繁|繁简|繁簡|繁中|繁字|繁内|繁外");
    private static final Pattern JPN=Pattern.compile(token(JAPANESE)+"|"+BILINGUAL_CN+"|中日|日文字幕");
    private static final Pattern BILINGUAL=Pattern.compile(token("(?:"+CHINESE+")"+LANGUAGE_SEPARATOR+"(?:"+JAPANESE+")|(?:"+JAPANESE+")"+LANGUAGE_SEPARATOR+"(?:"+CHINESE+")")
            +"|"+BILINGUAL_CN+"|双语|雙語|同屏|bilingual");
    private static final Pattern BD_SOURCE=Pattern.compile(token(BD));
    private static final Pattern WEB_SOURCE=Pattern.compile(token(WEB));
    private static final Pattern TV_SOURCE=Pattern.compile(token(TV));
    private static final Pattern DVD_SOURCE=Pattern.compile(token(DVD));
    private static final Pattern ASS=Pattern.compile(token("ASS|SSA"));
    private static final Pattern SRT=Pattern.compile(token("SRT|VTT"));
    private static final Pattern PGS=Pattern.compile(token("PGS|SUP"));
    private static final Pattern TEN_BIT=Pattern.compile(token("10[- ]?bit|Hi10P|Ma10p|Main10|YUV420P10"));
    private static final Pattern EIGHT_BIT=Pattern.compile(token("8[- ]?bit|Hi8P"));
    private static final Pattern DV=Pattern.compile(token("Dolby[ ._-]?Vision|DoVi|DV"));
    private static final Pattern HDR10_PLUS=Pattern.compile(token("HDR10\\+"));
    private static final Pattern HDR10=Pattern.compile(token("HDR10|HDR"));
    private static final Pattern SDR=Pattern.compile(token("SDR"));
    private static final Pattern FLAC=Pattern.compile(token("FLAC"));
    private static final Pattern OPUS=Pattern.compile(token("OPUS"));
    private static final Pattern AAC=Pattern.compile(token("AAC"));
    private static final Pattern AC3=Pattern.compile(token("E-?AC-?3|DDP|DD\\+|AC-?3|DD5\\.1"));
    private static final Pattern HEVC=Pattern.compile(token("HEVC|H[ .]?265|X265"));
    private static final Pattern AVC=Pattern.compile(token("AVC|H[ .]?264|X264"));
    private static final Pattern AV1=Pattern.compile(token("AV1"));
    private static final Pattern CONTAINER=Pattern.compile("(?i)(?:[.\\[_]|\\s)(mkv|mp4|avi|webm|ts)(?=[\\]_/]|\\s|$)");
    private static final Pattern LEADING_TAG=Pattern.compile("\\G\\s*[\\[【〖]([^\\]】〗]{1,100})[\\]】〗]");
    private static final Pattern EPISODE_METADATA=Pattern.compile("(?i)[\\[【〖(（]\\s*(?:\\d{1,2}月新番|第\\s*\\d{1,3}\\s*季|\\d{1,2}\\s*bit|(?:19|20)\\d{2})\\s*[\\]】〗)）]");

    private static String token(String alternatives) {
        return "(?i)(?<![A-Za-z0-9])(?:"+alternatives+")(?![A-Za-z0-9])";
    }

    public Release parse(String title,String subjectId,String source) {
        Release r=new Release(); r.setTitle(title); r.setSubjectId(subjectId); r.setSource(source);
        String s=title==null?"":title;
        if(s.matches("(?is).*(?:director[’']?s[ ._-]*cut|导演剪辑|導演剪輯).*")) r.setContentEdition("DIRECTORS_CUT");
        else if(s.matches("(?is).*(?:总集篇|總集篇|\\brecap\\b|\\bcompilation\\b).*")) r.setContentEdition("RECAP");
        else if(s.matches("(?is).*(?:extended[ ._-]*(?:cut|edition)|加长版|加長版|完全版).*")) r.setContentEdition("EXTENDED");
        Matcher se=SEASON_EP.matcher(s);
        if(se.find()) {
            r.setSeason(Integer.parseInt(se.group(1))); r.getEpisodes().add(number(se.group(2)));
            if(se.group(3)!=null) {
                var start=new java.math.BigDecimal(se.group(2)); int end=Integer.parseInt(se.group(3));
                if(start.stripTrailingZeros().scale()<=0&&end>=start.intValue()&&end-start.intValue()<=500) for(int n=start.intValue();n<=end;n++) r.getEpisodes().add(Integer.toString(n));
            }
        }
        else {
            Matcher ep=EPISODE.matcher(EPISODE_METADATA.matcher(s).replaceAll(" "));
            while(ep.find()) {
                double first=Double.parseDouble(ep.group(1));
                boolean year=ep.group().matches("^[\\[【〖(（]\\s*(?:19|20)\\d{2}\\s*[\\]】〗)）]$");
                if(Set.of(480D,576D,720D,1080D,2160D,4320D).contains(first) || year || first<0) continue;
                if(ep.group(2)==null) r.getEpisodes().add(number(ep.group(1)));
                else {
                    int end=Integer.parseInt(ep.group(2));
                    if(first%1!=0||end<first||end-first>500) continue;
                    for(int n=(int)first;n<=end;n++) r.getEpisodes().add(Integer.toString(n));
                }
                break;
            }
        }
        boolean normalBatch=r.getEpisodes().size()>1;
        Matcher special=Pattern.compile("(?i)\\b(?:SP|OVA|OAD)[ ._-]*(\\d{1,4}(?:\\.\\d+)?)(?:\\s*[-~–]\\s*(\\d{1,4}))?").matcher(s);
        if(special.find()&&!normalBatch) {
            r.getEpisodes().clear(); r.getEpisodes().add(number(special.group(1))); r.setChapterType("SPECIAL");
            if(special.group(2)!=null) {
                var start=new java.math.BigDecimal(special.group(1)); int end=Integer.parseInt(special.group(2));
                if(start.stripTrailingZeros().scale()<=0&&end>=start.intValue()&&end-start.intValue()<=500) for(int n=start.intValue();n<=end;n++) r.getEpisodes().add(Integer.toString(n));
            }
        }
        Matcher seasonOnly=Pattern.compile("(?i)\\bS(\\d{1,3})\\b|第([一二三四五六七八九十\\d]{1,3})季").matcher(s);
        if(r.getSeason()==null&&seasonOnly.find()) {
            if(seasonOnly.group(1)!=null) r.setSeason(Integer.parseInt(seasonOnly.group(1)));
            else { String n=seasonOnly.group(2); if(n.matches("\\d+")) r.setSeason(Integer.parseInt(n)); else if(n.length()==1) r.setSeason("一二三四五六七八九十".indexOf(n)+1); }
        }
        if(r.getSeason()==null) {
            Matcher englishSeason=Pattern.compile("(?i)\\bSeason\\s*(\\d{1,3})\\b|\\b(\\d{1,3})(?:st|nd|rd|th)\\s+Season\\b").matcher(s);
            if(englishSeason.find()) r.setSeason(Integer.parseInt(englishSeason.group(1)!=null?englishSeason.group(1):englishSeason.group(2)));
        }
        if(!normalBatch&&Pattern.compile("(?i)(?:\\b(?:SP|OVA|OAD|NCOP|NCED|OP|ED|PV)\\b|总集篇|總集篇|特别篇|特別篇)").matcher(s).find()) {
            if(s.matches("(?is).*\\b(?:NCOP|NCED|OP|ED|PV)\\b.*")) r.setChapterType("EXTRA");
            else r.setChapterType("SPECIAL");
        }
        Matcher resolution=Pattern.compile("(?i)(?<!\\d)(2160|1080|720|480)[pi](?![A-Za-z0-9])").matcher(s);
        if(resolution.find()) r.setResolution(Integer.parseInt(resolution.group(1)));
        else if(s.matches("(?is).*\\b4K\\b.*")) r.setResolution(2160);
        else {
            Matcher dimensions=Pattern.compile("(?i)(?<!\\d)\\d{3,4}\\s*[x×]\\s*(2160|1080|720|480)(?![A-Za-z0-9])").matcher(s);
            if(dimensions.find()) r.setResolution(Integer.parseInt(dimensions.group(1)));
        }
        Matcher group=LEADING_TAG.matcher(s);
        while(group.find()) {
            String g=group.group(1).strip();
            if(g.isEmpty()||METADATA_TAG.matcher(g).matches()) continue;
            r.getGroups().addAll(FansubNames.split(g));
            break;
        }
        if(CHS.matcher(s).find()) r.getLanguages().add("CHS");
        if(CHT.matcher(s).find()) r.getLanguages().add("CHT");
        if(JPN.matcher(s).find()) r.getLanguages().add("JPN");
        if(s.contains("简日繁")||s.contains("簡日繁")||s.contains("简繁日")||s.contains("簡繁日")) r.getLanguages().addAll(List.of("CHS","CHT","JPN"));
        if(Collections.disjoint(r.getLanguages(),Set.of("CHS","CHT"))&&s.matches("(?is).*(?:中字|中文).*")) r.getLanguages().add("ZHO");
        if(BILINGUAL.matcher(s).find()) r.setSubtitleLayout("BILINGUAL");
        if(s.matches("(?is).*(?:硬字幕|内嵌|內嵌|hardsub).*$")) r.setSubtitlePackaging("HARD");
        else if(s.matches("(?is).*(?:外挂|外掛|external).*$")) r.setSubtitlePackaging("EXTERNAL");
        else if(s.matches("(?is).*(?:内封|內封|softsub).*$")) r.setSubtitlePackaging("SOFT");
        if(HEVC.matcher(s).find()) r.setCodec("HEVC");
        else if(AVC.matcher(s).find()) r.setCodec("AVC");
        else if(AV1.matcher(s).find()) r.setCodec("AV1");
        if(BD_SOURCE.matcher(s).find()) r.setSourceType("BD");
        else if(WEB_SOURCE.matcher(s).find()) r.setSourceType("WEB");
        else if(TV_SOURCE.matcher(s).find()) r.setSourceType("TV");
        else if(DVD_SOURCE.matcher(s).find()) r.setSourceType("DVD");
        if(ASS.matcher(s).find()) r.setSubtitleFormat("ASS");
        else if(SRT.matcher(s).find()) r.setSubtitleFormat("SRT");
        else if(PGS.matcher(s).find()) r.setSubtitleFormat("PGS");
        if(TEN_BIT.matcher(s).find()) r.setBitDepth("10BIT");
        else if(EIGHT_BIT.matcher(s).find()) r.setBitDepth("8BIT");
        if(DV.matcher(s).find()) r.setHdr("DV");
        else if(HDR10_PLUS.matcher(s).find()) r.setHdr("HDR10+");
        else if(HDR10.matcher(s).find()) r.setHdr("HDR10");
        else if(SDR.matcher(s).find()) r.setHdr("SDR");
        if(FLAC.matcher(s).find()) r.setAudioCodec("FLAC");
        else if(OPUS.matcher(s).find()) r.setAudioCodec("OPUS");
        else if(AAC.matcher(s).find()) r.setAudioCodec("AAC");
        else if(AC3.matcher(s).find()) r.setAudioCodec("AC3");
        Matcher format=CONTAINER.matcher(s);
        if(format.find()) r.setContainer(format.group(1).toLowerCase(Locale.ROOT));
        Matcher revision=Pattern.compile("(?i)(?:\\b|(?<=\\d))v([1-9]\\d?)\\b").matcher(s);
        r.setCorrection(revision.find()?Integer.parseInt(revision.group(1)):s.contains("修正")||s.contains("修复")?2:1);
        r.getEvidence().add(new Evidence(source,"releaseTitle",s.substring(0,Math.min(s.length(),12000))));
        return r;
    }
    public static String number(String n) {
        if(n==null||n.length()>20) throw new IllegalArgumentException("章节编号无效");
        var value=new java.math.BigDecimal(n).stripTrailingZeros();
        if(value.signum()<0||value.compareTo(java.math.BigDecimal.valueOf(100000))>0||value.scale()>6) throw new IllegalArgumentException("章节编号无效");
        return value.toPlainString();
    }
    public static String canonicalHash(String value) {
        if(value==null) return null;
        Matcher m=Pattern.compile("(?i)(?:urn:btih:)?([0-9a-f]{40})(?:&|$)").matcher(value);
        if(m.find()) return m.group(1).toLowerCase(Locale.ROOT);
        Matcher b32=Pattern.compile("(?i)(?:urn:btih:)([A-Z2-7]{32})(?:&|$)").matcher(value);
        if(b32.find()) return java.util.HexFormat.of().formatHex(cn.hutool.core.codec.Base32.decode(b32.group(1).toUpperCase(Locale.ROOT)));
        try {
            var uri=java.net.URI.create(value);
            if(Set.of("https","http").contains(Objects.toString(uri.getScheme(),"").toLowerCase(Locale.ROOT))&&uri.getHost()!=null&&uri.getUserInfo()==null) {
                Matcher file=Pattern.compile("(?i)(?:^|/)([0-9a-f]{40})\\.torrent$").matcher(Objects.toString(uri.getPath(),""));
                if(file.find()) return file.group(1).toLowerCase(Locale.ROOT);
            }
        } catch(IllegalArgumentException malformed) { return null; }
        return null;
    }
}
