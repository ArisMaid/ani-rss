package ani.rss.upgrade;

import ani.rss.entity.Mikan;
import ani.rss.service.MikanService;
import ani.rss.upgrade.UpgradeModels.*;
import ani.rss.util.other.ConfigUtil;
import org.jsoup.Jsoup;
import org.springframework.stereotype.Service;
import java.net.URI;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Pattern;

/** Mikan's real season menu and directory; Bangumi remains the premiere authority. */
@Service
public class MikanQuarterCatalog {
    private final MikanService mikan;
    private final UpgradeRepository repository;
    public MikanQuarterCatalog(MikanService mikan,UpgradeRepository repository) { this.mikan=mikan; this.repository=repository; }
    public List<Mikan.Season> seasons() {
        var result=mikan.catalog(new Mikan.Season());
        if(result.getSeasons()==null||result.getSeasons().isEmpty()) throw new UpgradeHttp.SourceFailure("MIKAN_SEASON_MENU_MISSING",true);
        var available=result.getSeasons().stream().filter(s->s.getYear()!=null&&s.getSeason()!=null&&List.of("冬","春","夏","秋").contains(s.getSeason()))
                .distinct().toList();
        if(available.isEmpty()) throw new UpgradeHttp.SourceFailure("MIKAN_SEASON_MENU_INVALID",false);
        return available;
    }
    public static void normalize(Campaign campaign) {
        if(!"MIKAN".equals(campaign.getCatalogSource())) {
            if(campaign.getCatalogSource()!=null&&!"DATE".equals(campaign.getCatalogSource())) throw new IllegalArgumentException("目录来源无效");
            campaign.setMikanYear(null); campaign.setMikanSeason(null); return;
        }
        if(campaign.getMikanYear()==null||campaign.getMikanYear()<1900||campaign.getMikanYear()>2200) throw new IllegalArgumentException("请选择有效年份");
        dates(campaign,quarterStart(campaign.getMikanYear(),campaign.getMikanSeason()));
    }
    private static LocalDate quarterStart(int year,String season) {
        int month=switch(Objects.toString(season,"")) { case "冬"->1; case "春"->4; case "夏"->7; case "秋"->10; default->throw new IllegalArgumentException("请选择冬、春、夏或秋季"); };
        return LocalDate.of(year,month,1);
    }
    static void dates(Campaign campaign,LocalDate start) {
        campaign.setStartDate(start.toString()); campaign.setEndDate(start.plusMonths(3).minusDays(1).toString());
    }
    public void validateSelection(Campaign campaign) {
        normalize(campaign);
        if("MIKAN".equals(campaign.getCatalogSource())&&seasons().stream().noneMatch(s->Objects.equals(s.getYear(),campaign.getMikanYear())&&Objects.equals(s.getSeason(),campaign.getMikanSeason())))
            throw new IllegalArgumentException("Mikan 尚未提供该年份、季度目录，请刷新后选择");
    }
    public List<MikanCatalogEntry> preview(int year,String season) {
        Campaign selection=new Campaign(); selection.setCatalogSource("MIKAN"); selection.setMikanYear(year); selection.setMikanSeason(season); validateSelection(selection);
        return entries(year,season);
    }
    private List<MikanCatalogEntry> entries(int year,String season) {
        Mikan result=mikan.catalog(new Mikan.Season().setYear(year).setSeason(season));
        if(result.getWeeks()==null) throw new UpgradeHttp.SourceFailure("MIKAN_DIRECTORY_MISSING",true);
        Map<String,MikanCatalogEntry> entries=new LinkedHashMap<>();
        var idPattern=Pattern.compile("/Home/Bangumi/(\\d+)$");
        for(var week:result.getWeeks()) if(week!=null&&week.getItems()!=null) for(var info:week.getItems()) {
            if(info==null||info.getUrl()==null) continue;
            var match=idPattern.matcher(URI.create(info.getUrl()).getPath());
            if(!match.find()||!sameSource(info.getUrl())) throw new UpgradeHttp.SourceFailure("MIKAN_DIRECTORY_ID_INVALID",false);
            MikanCatalogEntry entry=new MikanCatalogEntry(); entry.setMikanId(match.group(1)); entry.setTitle(info.getTitle()); entry.setCategory(week.getWeekLabel()); entry.setUrl(info.getUrl()); entry.setCover(info.getCover());
            entries.putIfAbsent(entry.getMikanId(),entry);
        }
        return new ArrayList<>(entries.values());
    }
    static String host() {
        String configured=ConfigUtil.snapshot().getMikanHost();
        return UpgradeHttp.base(UpgradeSettings.blank(configured)?"https://mikanani.me":configured.strip());
    }
    private static boolean sameSource(String url) {
        URI source=URI.create(host()), target=URI.create(UpgradeHttp.resourceUrl(url));
        return Objects.equals(source.getHost(),target.getHost())&&source.getPort()==target.getPort()&&Objects.equals(source.getScheme(),target.getScheme());
    }
    public record Binding(String subjectId,List<String> feeds) { public Binding { feeds=List.copyOf(feeds); } }
    public static Binding binding(String html,String url) {
        var document=Jsoup.parse(html,url);
        var mikanId=Pattern.compile("/Home/Bangumi/(\\d+)$").matcher(URI.create(url).getPath());
        if(!mikanId.find()) throw new IllegalArgumentException("Mikan 条目地址无效");
        String subject=subjectId(document);
        Set<String> feeds=new LinkedHashSet<>();
        for(var link:document.select("a[href]")) {
            String href=link.absUrl("href");
            if(href.isBlank()) continue;
            URI uri;
            try { uri=URI.create(href); } catch(IllegalArgumentException invalidNavigation) { continue; }
            if(!"/RSS/Bangumi".equalsIgnoreCase(uri.getPath())||!sameSource(href)) continue;
            var ids=Arrays.stream(Objects.toString(uri.getQuery(),"").split("&"))
                    .filter(param->param.regionMatches(true,0,"bangumiId=",0,10)).map(param->param.substring(10)).toList();
            if(ids.equals(List.of(mikanId.group(1)))) feeds.add(href);
        }
        var aggregate=feeds.stream().filter(feed->!Objects.toString(URI.create(feed).getQuery(),"").toLowerCase(Locale.ROOT).contains("subgroupid=")).toList();
        return new Binding(subject,aggregate.isEmpty()?new ArrayList<>(feeds):aggregate);
    }
    static boolean feedMatches(String feed,Set<String> mikanIds) {
        return java.util.regex.Pattern.compile("(?i)[?&]bangumiId=([0-9]+)(?:[&#]|$)").matcher(feed).results()
                .anyMatch(match->mikanIds.contains(match.group(1)));
    }
    private static String subjectId(org.jsoup.nodes.Document document) {
        Set<String> ids=new LinkedHashSet<>();
        for(var link:document.select(".bangumi-info a[href]")) {
            URI uri;
            try { uri=URI.create(link.absUrl("href")); } catch(RuntimeException e) { continue; }
            if(!Set.of("bgm.tv","bangumi.tv","chii.in").contains(Objects.toString(uri.getHost(),""))) continue;
            var match=Pattern.compile("^/subject/(\\d+)/?$").matcher(Objects.toString(uri.getPath(),"")); if(match.matches()) ids.add(match.group(1));
        }
        if(ids.size()!=1) throw new UpgradeHttp.SourceFailure(ids.isEmpty()?"MIKAN_SUBJECT_LINK_MISSING":"MIKAN_SUBJECT_LINK_CONFLICT",false);
        return ids.iterator().next();
    }
    /** Resolve only the title the user is cancelling, using the configured Mikan origin. */
    public String exclusionSubject(String mikanId) {
        if(mikanId==null||!mikanId.matches("[0-9]{1,18}")) throw new IllegalArgumentException("Mikan 作品 ID 无效");
        String url=host()+"/Home/Bangumi/"+mikanId;
        return subjectId(Jsoup.parse(UpgradeHttp.getText(url),url));
    }
    /** At most three detail requests per scheduler step, with durable snapshot and offset. */
    public boolean scanStep(Campaign campaign,SubjectCatalogProvider subjects) {
        boolean current="CURRENT_SEASON".equals(campaign.effectiveScopeMode());
        if(current&&!updateCurrentSeason(campaign)) return false;
        String id="mikan-catalog:"+campaign.getId();
        Cursor cursor=repository.get("upgrade_scan_cursors",id,Cursor.class).orElseGet(Cursor::new);
        if(cursor.isComplete()) return true;
        if(cursor.getMikanEntries()==null) {
            cursor.setMikanEntries(current?entries(campaign.getActiveYear(),campaign.getActiveSeason()):preview(campaign.getMikanYear(),campaign.getMikanSeason()));
            cursor.setTotal(cursor.getMikanEntries().size());
            cursor.setId(id); cursor.setScope(campaign.getId()); cursor.setScanStarted(System.currentTimeMillis()); save(cursor);
        }
        int stop=Math.min(cursor.getOffset()+3,cursor.getMikanEntries().size());
        for(int i=cursor.getOffset();i<stop;i++) {
            var entry=cursor.getMikanEntries().get(i);
            if((campaign.getExcludedMikanIds()!=null&&campaign.getExcludedMikanIds().contains(entry.getMikanId()))
                    ||(campaign.getExcludedMikanSubjects()!=null&&campaign.getExcludedMikanSubjects().containsKey(entry.getMikanId()))) {
                cursor.setOffset(i+1); save(cursor); continue;
            }
            try {
                Binding binding=binding(UpgradeHttp.getText(entry.getUrl()),entry.getUrl());
                var subject=subjects.detail(binding.subjectId());
                if(!binding.subjectId().equals(UpgradeHttp.string(subject,"id"))||UpgradeHttp.integer(subject,"type",0)!=2)
                    throw new UpgradeHttp.SourceFailure("MIKAN_SUBJECT_IDENTITY_CONFLICT",false);
                Target target=subjects.accept(campaign,subject,"BANGUMI_DETAIL",true,entry.getMikanId());
                if(target!=null) {
                    if(entry.getTitle()!=null&&!entry.getTitle().isBlank()&&!target.getAliases().contains(entry.getTitle())) target.getAliases().add(entry.getTitle());
                    Set<String> feeds=new LinkedHashSet<>(target.getRssUrls()); feeds.addAll(binding.feeds()); target.getVerifiedRssUrls().addAll(binding.feeds()); target.setRssUrls(new ArrayList<>(feeds));
                    repository.save("upgrade_targets",target.getId(),target.getLibraryId(),target.getSubjectId()+":"+target.getLibraryId(),target.getState(),target.getRevision(),target);
                }
            } catch(UpgradeHttp.SourceFailure failure) {
                cursor.setError(entry.getTitle()+"："+failure.getMessage());
                if(failure.retryable()) { save(cursor); throw failure; }
                // Continue valid titles, retain unresolved evidence and never claim complete coverage.
                cursor.setCoverageIncomplete(true); repository.event(campaign.getId(),failure.getMessage(),entry.getTitle()+" "+entry.getUrl());
            }
            cursor.setOffset(i+1); save(cursor);
        }
        if(cursor.getOffset()>=cursor.getTotal()) { cursor.setComplete(true); cursor.setLastSuccess(System.currentTimeMillis()); if(!cursor.isCoverageIncomplete()) cursor.setError(null); save(cursor); }
        return cursor.isComplete();
    }
    private boolean updateCurrentSeason(Campaign campaign) {
        List<Mikan.Season> available=seasons();
        Mikan.Season current=available.stream().filter(season->Boolean.TRUE.equals(season.getSelect())).findFirst().orElse(available.get(0));
        if(Objects.equals(current.getYear(),campaign.getActiveYear())&&Objects.equals(current.getSeason(),campaign.getActiveSeason())) return true;
        return ani.rss.persistence.DatabaseManager.transaction(connection -> {
            Campaign latest=repository.get("upgrade_campaigns",campaign.getId(),Campaign.class).orElse(campaign);
            if(!latest.isEnabled()||"DELETED".equals(latest.getState())||latest.getRevision()!=campaign.getRevision()) return false;
            campaign.setActiveYear(current.getYear());
            campaign.setActiveSeason(current.getSeason());
            dates(campaign,quarterStart(current.getYear(),current.getSeason()));
            repository.save("upgrade_campaigns",campaign.getId(),null,null,"ENABLED",campaign.getRevision(),campaign);
            for(String prefix:List.of("mikan-catalog:","catalog:")) {
                Cursor cursor=new Cursor(); cursor.setId(prefix+campaign.getId()); cursor.setScope(campaign.getId());
                repository.save("upgrade_scan_cursors",cursor.getId(),campaign.getId(),null,"PENDING",1,cursor);
            }
            return true;
        });
    }
    private void save(Cursor cursor) { repository.save("upgrade_scan_cursors",cursor.getId(),cursor.getScope(),null,cursor.isComplete()?(cursor.isCoverageIncomplete()?"INCOMPLETE":"COMPLETE"):"SCANNING",1,cursor); }
}
