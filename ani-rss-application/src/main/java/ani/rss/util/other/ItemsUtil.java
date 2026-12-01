package ani.rss.util.other;

import ani.rss.commons.CacheUtils;
import ani.rss.commons.FileUtils;
import ani.rss.commons.RegexRuleMatcher;
import ani.rss.entity.Ani;
import ani.rss.entity.Config;
import ani.rss.entity.Item;
import ani.rss.entity.StandbyRss;
import ani.rss.upgrade.SubscriptionQualitySelector;
import ani.rss.upgrade.SubscriptionReleaseHistory;
import ani.rss.upgrade.ReleaseAnalysisService;
import ani.rss.enums.NotificationStatusEnum;
import ani.rss.enums.StringEnum;
import ani.rss.util.basic.HttpReq;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.date.DateTime;
import cn.hutool.core.date.DateUnit;
import cn.hutool.core.date.DateUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.lang.Assert;
import cn.hutool.core.text.StrFormatter;
import cn.hutool.core.thread.ThreadUtil;
import cn.hutool.core.util.*;
import lombok.extern.slf4j.Slf4j;
import org.w3c.dom.*;

import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;


@Slf4j
public class ItemsUtil {
    public record RawRelease(String id, String title, String enclosure) {}

    /** Preserves every same-episode release for quality analysis. */
    public static List<RawRelease> getItemsRaw(String rssUrl) {
        return parseRaw(getRss(rssUrl));
    }
    public static List<RawRelease> parseRaw(String xml) {
        Document document = XmlUtil.readXML(xml);
        NodeList nodes = document.getElementsByTagName("item");
        List<RawRelease> result = new ArrayList<>();
        for (int index = 0; index < nodes.getLength(); index++) {
            Element node = (Element) nodes.item(index);
            NodeList titles = node.getElementsByTagName("title");
            NodeList enclosures = node.getElementsByTagName("enclosure");
            if (titles.getLength() == 0) continue;
            String title = titles.item(0).getTextContent();
            String enclosure = enclosures.getLength() == 0 ? "" : ((Element) enclosures.item(0)).getAttribute("url").strip();
            NodeList links = node.getElementsByTagName("link");
            for(int i=0;i<links.getLength();i++) {
                String link=links.item(i).getTextContent().strip();
                if(isTorrentLink(link)) enclosure=link;
            }
            if(enclosure.isBlank()) {
                NodeList torrents=node.getElementsByTagName("torrent");
                if(torrents.getLength()>0) {
                    Element magnet=XmlUtil.getElement((Element)torrents.item(0),"magneturi");
                    if(magnet!=null) enclosure=magnet.getTextContent().strip();
                }
            }
            if(enclosure.isBlank()) continue;
            NodeList ids = node.getElementsByTagName("guid");
            String id = ids.getLength() == 0 ? enclosure : ids.item(0).getTextContent();
            result.add(new RawRelease(id,title,enclosure));
        }
        return result;
    }

    public static boolean isTorrentLink(String value) {
        try {
            var uri=java.net.URI.create(value);
            return ("http".equalsIgnoreCase(uri.getScheme())||"https".equalsIgnoreCase(uri.getScheme()))
                    &&uri.getHost()!=null&&uri.getUserInfo()==null
                    &&uri.getPath().toLowerCase(Locale.ROOT).endsWith(".torrent");
        } catch(IllegalArgumentException e) { return false; }
    }

    /**
     * 获取视频列表
     *
     * @param ani 订阅
     * @return 视频列表
     */
    public static List<Item> getItems(Ani ani) {
        return getItems(ani,false);
    }

    /** Only the subscription scanner publishes candidates and source cursors. */
    public static List<Item> scanItems(Ani ani) {
        return getItems(ani,true);
    }

    private static List<Item> getItems(Ani ani,boolean recordHistory) {
        Config config=ConfigUtil.CONFIG;
        List<Item> items=new ArrayList<>(readFeed(ani,ani.getUrl(),StrUtil.blankToDefault(ani.getSubgroup(),"未知字幕组"),recordHistory));
        items.forEach(item->item.setMaster(true));
        if(config.getStandbyRss()) {
            for(StandbyRss rss:ani.getStandbyRssList()) {
                ThreadUtil.sleep(1000);
                Ani source=ObjUtil.clone(ani);
                source.setOffset(rss.getOffset());
                var standby=readFeed(source,rss.getUrl(),StrUtil.blankToDefault(rss.getLabel(),"未知字幕组"),recordHistory);
                standby.forEach(item->item.setMaster(false));
                items.addAll(standby);
            }
        }
        if(SubscriptionQualitySelector.enabled(ani)) items=rank(ani,items);
        else if(config.getStandbyRss()) items=config.getCoexist()?CollUtil.distinct(items,Item::getReName,false):CollUtil.distinct(items,it->it.getEpisode().toString(),false);
        items.sort(Comparator.comparingDouble(Item::getEpisode));
        return items;
    }

    /**
     * 获取视频列表
     *
     * @param ani          订阅
     * @param rssUrl       RSS链接
     * @param subgroupName 字幕组名
     * @return 视频列表
     */
    public static List<Item> getItems(Ani ani, String rssUrl, String subgroupName) {
        List<Item> items=readFeed(ani,rssUrl,subgroupName,false);
        return SubscriptionQualitySelector.enabled(ani)?rank(ani,items):items;
    }

    private static List<Item> rank(Ani ani,List<Item> items) {
        List<Item> selected=SubscriptionQualitySelector.select(ani,items);
        selected.forEach(item->RenameUtil.rename(ani,item));
        return selected;
    }

    private static List<Item> readFeed(Ani ani,String rssUrl,String subgroupName,boolean recordHistory) {
        Config config = ConfigUtil.CONFIG;

        String xml;
        RuntimeException fetchFailure=null;
        try { xml=getRss(rssUrl); }
        catch(RuntimeException failure) {
            fetchFailure=failure;
            xml="<rss><channel/></rss>";
        }

        List<Item> items = new ArrayList<>();

        Document document = XmlUtil.readXML(xml);
        if(recordHistory) SubscriptionReleaseHistory.recordSource(ani,rssUrl,fetchFailure==null);
        Node channel = document.getElementsByTagName("channel").item(0);
        NodeList childNodes = channel.getChildNodes();
        for (int i = childNodes.getLength() - 1; i >= 0; i--) {
            Node item = childNodes.item(i);
            String nodeName = item.getNodeName();
            if (!nodeName.equals("item")) {
                continue;
            }
            String itemTitle = "";
            String torrent = "";
            String length = "";
            String infoHash = "";

            String formatSize = "0MiB";

            DateTime pubDate = null;

            NodeList itemChildNodes = item.getChildNodes();
            for (int j = 0; j < itemChildNodes.getLength(); j++) {
                Node itemChild = itemChildNodes.item(j);
                String itemChildNodeName = itemChild.getNodeName();
                if (itemChildNodeName.equals("title")) {
                    itemTitle = itemChild.getTextContent();
                }

                if (itemChildNodeName.equals("enclosure")) {
                    NamedNodeMap attributes = itemChild.getAttributes();
                    torrent = attributes.getNamedItem("url").getNodeValue();
                    length = Optional.of(attributes)
                            .map(it -> it.getNamedItem("length"))
                            .map(Node::getNodeValue)
                            .filter(NumberUtil::isLong)
                            .orElse("1");

                    if (ReUtil.contains(StringEnum.MAGNET_REG, torrent)) {
                        infoHash = ReUtil.get(StringEnum.MAGNET_REG, torrent, 1);
                    }
                    if (ReUtil.contains(StringEnum.ED2K_REG, torrent)) {
                        infoHash = ReUtil.get(StringEnum.ED2K_REG, torrent, 3);
                    }
                }

                if ("guid".equals(itemChildNodeName)) {
                    if (ReUtil.isMatch("^([a-z]|[0-9])+$", itemChild.getTextContent())) {
                        infoHash = itemChild.getTextContent();
                    }
                }

                if ("nyaa:infoHash".equals(itemChildNodeName)) {
                    infoHash = itemChild.getTextContent();
                }
                if (itemChildNodeName.equals("nyaa:size")) {
                    formatSize = itemChild.getTextContent();
                }

                if (itemChildNodeName.equals("pubDate")) {
                    try {
                        pubDate = DateUtil.parse(itemChild.getTextContent());
                    } catch (Exception ignored) {
                    }
                }

                if (itemChildNodeName.equals("torrent")) {
                    try {
                        Element infoHashEl = XmlUtil.getElement((Element) itemChild, "infohash");
                        if (Objects.nonNull(infoHashEl)) {
                            infoHash = infoHashEl.getTextContent();
                        }

                        Element pubDateEl = XmlUtil.getElement((Element) itemChild, "pubDate");
                        if (Objects.nonNull(pubDateEl) && Objects.isNull(pubDate)) {
                            String pubDateStr = pubDateEl.getTextContent();
                            pubDate = DateUtil.parse(pubDateStr);
                        }

                        Element contentLength = XmlUtil.getElement((Element) itemChild, "contentLength");
                        if (Objects.nonNull(contentLength) && StrUtil.isBlank(length)) {
                            length = contentLength.getTextContent();
                        }

                        Element magneturi = XmlUtil.getElement((Element) itemChild, "magneturi");
                        if (Objects.nonNull(magneturi) && StrUtil.isBlank(torrent)) {
                            torrent = magneturi.getTextContent();
                        }
                    } catch (Exception ignored) {
                    }
                }

                if (itemChildNodeName.equals("link")) {
                    String link = itemChild.getTextContent();
                    if (link.endsWith(".torrent")) {
                        torrent = link;
                    }
                }

            }

            if (StrUtil.isBlank(torrent)) {
                continue;
            }

            if (StrUtil.isBlank(infoHash)) {
                infoHash = FileUtil.mainName(torrent);
            }

            infoHash = infoHash.toLowerCase();
            infoHash = URLUtil.decode(infoHash);
            String canonical=ReleaseAnalysisService.canonicalHash(torrent);
            if(canonical!=null) infoHash=canonical;

            try {
                length = StrUtil.nullToDefault(length, "0");
                if (formatSize.equals("0MiB")) {
                    formatSize = FileUtils.formatSize(Long.parseLong(length), true);
                }
            } catch (Exception e) {
                log.warn(e.getMessage());
            }

            Item addNewItem = new Item();

            addNewItem
                    .setSubgroup(subgroupName)
                    .setEpisode(1.0)
                    .setTitle(itemTitle)
                    .setReName(itemTitle)
                    .setTorrent(torrent)
                    .setInfoHash(infoHash)
                    .setLength(NumberUtil.isLong(length)?Long.parseLong(length):0L)
                    .setFormatSize(formatSize)
                    .setPubDate(pubDate);

            if (!isAllowedByDownloadRules(ani, addNewItem, config)) {
                continue;
            }
            items.add(addNewItem);
        }

        items = SubscriptionReleaseHistory.merge(ani,rssUrl,items,recordHistory);
        if(fetchFailure!=null) {
            if(items.isEmpty()) throw fetchFailure;
            log.warn("订阅来源暂不可用，继续历史候选 subscriptionId:{}",ani.getId());
        }
        items = items.stream()
                .filter(item -> {
                    try {
                        if(SubscriptionQualitySelector.enabled(ani)) item.setSourceOffset(ani.getOffset());
                        return RenameUtil.rename(ani, item);
                    } catch (Exception e) {
                        log.error("解析rss视频集次出现问题");
                        log.error(e.getMessage(), e);
                    }
                    return false;
                }).toList();
        if(SubscriptionQualitySelector.enabled(ani)) return items;
        return CollUtil.distinct(items, item -> item.getEpisode().toString(), true);
    }

    /**
     * Applies the exact subscription/global title rules used while parsing RSS.
     * Recovery reuses this policy so a later setting change cannot revive an
     * item that the normal feed path would now reject.
     */
    public static boolean isAllowedByDownloadRules(Ani ani, Item item, Config config) {
        return config!=null&&isAllowedByDownloadRules(ani,item,ObjectUtil.defaultIfNull(config.getExclude(),List.of()));
    }

    public static boolean isAllowedBySubscriptionRules(Ani ani,Item item) {
        return isAllowedByDownloadRules(ani,item,List.of());
    }

    private static boolean isAllowedByDownloadRules(Ani ani,Item item,List<String> globalExcludes) {
        if(ani==null||item==null) return false;
        String title = StrUtil.nullToEmpty(item.getTitle());
        String subgroupName = StrUtil.blankToDefault(item.getSubgroup(), "未知字幕组");
        Function<String, String> applicableRule = rule -> {
            String subgroup = ReUtil.get(StringEnum.SUBGROUP_REG_STR, rule, 1);
            if (StrUtil.isBlank(subgroup)) {
                return rule;
            }
            if (subgroup.equals(subgroupName)) {
                return ReUtil.get(StringEnum.SUBGROUP_REG_STR, rule, 2);
            }
            return "";
        };

        List<String> excludes = ObjectUtil.defaultIfNull(ani.getExclude(), List.of());
        if (excludes.stream().map(applicableRule).filter(StrUtil::isNotBlank)
                .anyMatch(rule -> RegexRuleMatcher.matches(rule, title, "subscription-exclude"))) {
            return false;
        }

        List<String> matches = ObjectUtil.defaultIfNull(ani.getMatch(), List.of());
        if (matches.stream().map(applicableRule).filter(StrUtil::isNotBlank)
                .anyMatch(rule -> RegexRuleMatcher.doesNotMatch(rule, title, "subscription-match"))) {
            return false;
        }

        return !Boolean.TRUE.equals(ani.getGlobalExclude()) || globalExcludes.stream()
                .map(applicableRule)
                .filter(StrUtil::isNotBlank)
                .noneMatch(rule -> RegexRuleMatcher.matches(rule, title, "global-exclude"));
    }

    /**
     * 获取rss内容
     *
     * @param url RSS链接
     * @return XML
     */
    public static String getRss(String url) {
        Config config = ConfigUtil.CONFIG;

        String xml = HttpReq.get(url)
                .timeout(config.getRssTimeout() * 1000)
                .thenFunction(res -> {
                    HttpReq.assertStatus(res);
                    HttpReq.assertXml(res);
                    return res.body();
                });

        Assert.notBlank(xml, "xml is blank");
        boolean isXml = StrUtil.startWith(xml, '<');
        Assert.isTrue(isXml, "xml error");

        return xml;
    }

    public static List<Integer> omitList(Ani ani, List<Item> items) {
        ArrayList<Integer> list = new ArrayList<>();
        Config config = ConfigUtil.CONFIG;
        Boolean omit = config.getOmit();
        if (!omit) {
            return list;
        }
        if (items.isEmpty()) {
            return list;
        }

        if (!ani.getOmit()) {
            return list;
        }

        Boolean ova = ani.getOva();
        if (ova) {
            return list;
        }

        int[] array = SubscriptionQualitySelector.enabled(ani)?items.stream().flatMap(item->SubscriptionQualitySelector.coveredEpisodes(ani,item).stream())
                .map(java.math.BigDecimal::new).filter(number->number.stripTrailingZeros().scale()<=0).mapToInt(java.math.BigDecimal::intValue).distinct().toArray()
                :items.stream().mapToInt(o -> o.getEpisode().intValue()).distinct().toArray();
        if(array.length==0) return list;
        int max = ArrayUtil.max(array);
        int min = ArrayUtil.min(array);
        if (max == min) {
            return list;
        }

        for (int ep = min; ep <= max; ep++) {
            if (ArrayUtil.contains(array, ep)) {
                // 包含该集
                continue;
            }
            if (50 < list.size()) {
                // 防止list过多
                return list;
            }
            list.add(ep);
        }
        return list;
    }

    /**
     * 检测是否缺集
     *
     * @param ani   订阅
     * @param items 资源列表
     */
    public static void omit(Ani ani, List<Item> items) {
        Config config = ConfigUtil.CONFIG;
        List<Integer> list = omitList(ani, items);

        if (list.isEmpty()) {
            return;
        }

        // 缺少集数大于10个时可能是误判。因此不进行通知
        if (list.size() > 10) {
            return;
        }

        Integer season = ani.getSeason();
        String title = ani.getTitle();
        String id = ani.getId();

        ArrayList<String> sList = new ArrayList<>();

        for (Integer ep : list) {
            String s = StrFormatter.format("缺少集数 {} S{}E{}", title, String.format("%02d", season), String.format("%02d", ep));
            String key = StrFormatter.format("omit:{}:ep-{}", id, ep);
            if (CacheUtils.containsKey(key)) {
                // 一天内已经提醒过了
                continue;
            }
            log.info(s);
            // 缓存一天 不重复发送
            CacheUtils.put(key, s, TimeUnit.DAYS.toMillis(1));
            sList.add(s);
        }

        if (sList.isEmpty()) {
            return;
        }

        NotificationUtil.send(config, ani, CollUtil.join(sList, "\n"), NotificationStatusEnum.OMIT);
    }

    public static int currentEpisodeNumber(Ani ani, List<Item> items) {
        if(SubscriptionQualitySelector.enabled(ani)) {
            var episodes=items.stream().flatMap(item->SubscriptionQualitySelector.coveredEpisodes(ani,item).stream()).map(java.math.BigDecimal::new)
                    .filter(number->number.stripTrailingZeros().scale()<=0).mapToInt(java.math.BigDecimal::intValue).distinct().toArray();
            return Boolean.TRUE.equals(ani.getDownloadNew())?Arrays.stream(episodes).max().orElse(0):episodes.length;
        }
        Config config = ConfigUtil.CONFIG;
        Boolean standbyRss = config.getStandbyRss();
        Boolean coexist = config.getCoexist();
        if (standbyRss && coexist) {
            // 开启多字幕组共存模式则只计算主rss集数
            items = items.stream()
                    .filter(Item::getMaster)
                    .toList();
        }

        // 过滤掉x.5集
        items = items
                .stream()
                .filter(it -> it.getEpisode() == it.getEpisode().intValue())
                .toList();

        if (items.isEmpty()) {
            return 0;
        }

        Boolean downloadNew = ani.getDownloadNew();
        if (downloadNew) {
            return items
                    .stream()
                    .mapToInt(item -> item.getEpisode().intValue())
                    .max()
                    .orElse(0);
        }
        return items.size();
    }

    /**
     * 摸鱼检测
     *
     * @param ani   订阅
     * @param items 资源列表
     */
    public static void procrastinating(Ani ani, List<Item> items) {
        Config config = ConfigUtil.CONFIG;
        Boolean procrastinating = config.getProcrastinating();
        Integer procrastinatingDay = config.getProcrastinatingDay();
        if (!procrastinating) {
            return;
        }

        procrastinating = ani.getProcrastinating();

        if (!procrastinating) {
            // 未开启摸鱼检测
            return;
        }

        Boolean procrastinatingMasterOnly = config.getProcrastinatingMasterOnly();
        if (procrastinatingMasterOnly) {
            // 仅启用主rss摸鱼检测
            items = items.stream()
                    .filter(Item::getMaster)
                    .toList();
        }

        if (ani.getTotalEpisodeNumber() > 0 && currentEpisodeNumber(ani, items) >= ani.getTotalEpisodeNumber()) return;

        items.stream()
                .map(Item::getPubDate)
                .filter(Objects::nonNull)
                .mapToLong(Date::getTime)
                .max()
                .ifPresent(t -> {
                    DateTime date = DateUtil.date(t);
                    DateTime now = DateTime.now();

                    // 时间不对
                    if (now.getTime() <= t) {
                        return;
                    }
                    long day = DateUtil.between(date, now, DateUnit.DAY);
                    if (procrastinatingDay > day) {
                        // 未达到指定摸鱼时间
                        return;
                    }

                    String id = ani.getId();
                    String title = ani.getTitle();

                    String text = StrFormatter.format("检测到{}, 已摸鱼{}天", title, day);

                    String key = StrFormatter.format("procrastinating:{}", id);

                    if (CacheUtils.containsKey(key)) {
                        // 一天内已经提醒过了
                        return;
                    }

                    CacheUtils.put(key, text, TimeUnit.DAYS.toMillis(1));
                    NotificationUtil.send(config, ani, text, NotificationStatusEnum.PROCRASTINATING);
                });
    }

    public static String getSubgroup(List<Item> items) {
        String reg = "^\\[(.+?)]";
        for (Item item : items) {
            String title = item.getTitle();
            if (!ReUtil.contains(reg, title)) {
                title = FileUtil.getName(title);
            }
            if (ReUtil.contains(reg, title)) {
                return ReUtil.get(reg, title, 1);
            }
        }
        return "未知字幕组";
    }

    /**
     * 判断是否为 x.5 集
     *
     * @param item 集数
     * @return 判断结果
     */
    public static Boolean is5(Item item) {
        if (Objects.isNull(item)) {
            return false;
        }
        return is5(item.getEpisode());
    }

    /**
     * 判断是否为 x.5 集
     *
     * @param episode 集数
     * @return 判断结果
     */
    public static Boolean is5(Double episode) {
        if (Objects.isNull(episode)) {
            return false;
        }
        return episode.intValue() != episode;
    }

}
