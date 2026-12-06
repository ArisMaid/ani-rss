export const dimensionLabels = {
    SUBTITLES: '字幕组合',
    GROUP: '字幕组',
    RESOLUTION: '分辨率',
    SOURCE: '来源类型',
    PACKAGING: '字幕封装',
    SUBTITLE_FORMAT: '字幕格式',
    CODEC: '视频编码',
    BIT_DEPTH: '色深',
    HDR: '动态范围',
    AUDIO: '音频编码',
    CORRECTION: '修订版本'
}

export const coreDimensions = ['SUBTITLES', 'GROUP', 'SOURCE', 'RESOLUTION', 'PACKAGING', 'SUBTITLE_FORMAT', 'CODEC', 'CORRECTION']
export const advancedDimensions = ['BIT_DEPTH', 'HDR', 'AUDIO']

export const scopeModeLabels = {
    QUARTER: '指定季度',
    DATE_RANGE: '自定义时间段'
}

export const actionModeLabels = {
    ARCHIVE_ONCE: '仅下载最优一次',
    AUTO_UPGRADE: '持续自动洗版'
}

export const batchPreferenceLabels = {
    ANY: '不限（单集与合集均可）',
    SINGLE_ONLY: '仅单集（拒绝合集）',
    PREFER_SINGLE: '优先单集',
    PREFER_BATCH: '优先合集'
}

export const resolutionOptions = [
    { value: 0, label: '不限分辨率' },
    { value: 480, label: '最低 480p' },
    { value: 720, label: '最低 720p' },
    { value: 1080, label: '最低 1080p' },
    { value: 2160, label: '最低 2160p / 4K' }
]

export const subjectTypeOptions = ['TV', 'WEB', '剧场版', 'OVA']

export const jobLabels = {
    QUEUED: '等待执行',
    DOWNLOADING: '下载中',
    VERIFYING: '媒体校验',
    READY_TO_COMMIT: '等待安装',
    INSTALLING: '安装中',
    INSTALLED: '新版已安装',
    CLEANING_OLD: '清理旧版',
    COMPLETED: '完成',
    CLEANUP_PENDING: '新版可用，清理待处理',
    WAITING_EVIDENCE: '等待补证',
    WAITING_AI: '等待 AI',
    NEEDS_REVIEW: '需人工处理',
    RETRY_WAIT: '等待重试',
    PAUSED: '已暂停',
    CANCELLED: '已取消',
    FAILED: '失败',
    WAITING_LIBRARY: '待关联媒体目录',
    NOT_BETTER: '未优于现有版本',
    UPGRADE: '满足升级条件',
    REJECTED: '不满足硬条件',
    IDENTITY_CONFLICT: '身份冲突',
    ANALYZING: '解析中',
    MONITORING: '追更监控中',
    NO_RESOURCE: '暂未找到资源',
    WAITING_PREMIERE: '等待播出',
    WAITING_PREMIERE_EVIDENCE: '首播日期待补证',
    UNAVAILABLE: '候选暂不可用',
    UNSUPPORTED: '不支持的资源格式',
    MERGED: '已归并资源身份',
    YIELDED_TO_MANUAL_SUBSCRIPTION: '已让权给首页订阅',
    SUPERSEDED_SEEDING: '已替换（旧文件做种中）',
    SUPERSEDED_RETAINED: '已替换（保留旧文件）',
    LOCAL_ADOPTED: '本地目录接管',
    EMBY_ADOPTED: 'Emby 接管',
    AUTOMATIC_UPGRADE: '自动化安装'
}

export const targetFilterGroups = [
    { key: 'ALL', label: '全部' },
    { key: 'ACTIVE', label: '监控中' },
    { key: 'YIELDED', label: '已让权' },
    { key: 'ATTENTION', label: '需处理' },
    { key: 'NO_RESOURCE', label: '暂缺资源' },
    { key: 'EXCLUDED', label: '已排除' }
]

export function targetStatusGroup(row) {
    if (!row) return 'ACTIVE'
    if (row.excluded) return 'EXCLUDED'
    if (row.yieldedSubscriptionId || row.state === 'YIELDED_TO_MANUAL_SUBSCRIPTION') return 'YIELDED'
    if (['NEEDS_REVIEW', 'FAILED', 'IDENTITY_CONFLICT', 'WAITING_LIBRARY', 'WAITING_PREMIERE_EVIDENCE'].includes(row.state)) return 'ATTENTION'
    if (row.state === 'NO_RESOURCE') return 'NO_RESOURCE'
    return 'ACTIVE'
}

export function statusTagType(state) {
    if (!state) return 'info'
    if (['COMPLETED', 'UPGRADE', 'INSTALLED', 'ACTIVE', 'AUTOMATIC_UPGRADE'].includes(state)) return 'success'
    if (['DOWNLOADING', 'VERIFYING', 'INSTALLING', 'READY_TO_COMMIT', 'MONITORING', 'ANALYZING', 'QUEUED', 'LOCAL_ADOPTED', 'EMBY_ADOPTED'].includes(state)) return 'primary'
    if (['CLEANUP_PENDING', 'NEEDS_REVIEW', 'RETRY_WAIT', 'WAITING_EVIDENCE', 'WAITING_AI', 'WAITING_LIBRARY', 'YIELDED_TO_MANUAL_SUBSCRIPTION', 'WAITING_PREMIERE_EVIDENCE', 'PAUSED'].includes(state)) return 'warning'
    if (['FAILED', 'REJECTED', 'IDENTITY_CONFLICT', 'UNSUPPORTED'].includes(state)) return 'danger'
    return 'info'
}

export function effectiveScopeMode(campaign) {
    if (campaign?.scopeMode === 'DATE_RANGE') return 'DATE_RANGE'
    if (campaign?.scopeMode === 'QUARTER') return 'QUARTER'
    return campaign?.catalogSource === 'DATE' ? 'DATE_RANGE' : 'QUARTER'
}

export function effectiveActionMode(campaign) {
    return campaign?.actionMode || 'AUTO_UPGRADE'
}

const seasonOrder = ['冬', '春', '夏', '秋']

export function quarterKey(q) {
    return q?.year && q?.season ? `${q.year}:${q.season}` : ''
}

export function parseQuarterKey(key) {
    const [y, season] = String(key || '').split(':')
    const year = Number(y)
    if (!Number.isInteger(year) || !seasonLabels[season]) return null
    return { year, season }
}

export function effectiveQuarters(campaign) {
    const raw = Array.isArray(campaign?.mikanQuarters) && campaign.mikanQuarters.length
        ? campaign.mikanQuarters
        : (campaign?.mikanYear && campaign?.mikanSeason ? [{ year: campaign.mikanYear, season: campaign.mikanSeason }] : [])
    const seen = new Set()
    const list = []
    for (const item of raw) {
        const key = quarterKey(item)
        if (!key || seen.has(key) || !seasonLabels[item.season]) continue
        seen.add(key)
        list.push({ year: Number(item.year), season: item.season })
    }
    return list.sort((a, b) => b.year - a.year || seasonOrder.indexOf(b.season) - seasonOrder.indexOf(a.season))
}

export function quartersSignature(quarters) {
    return effectiveQuarters({ mikanQuarters: quarters }).map(quarterKey).join(',')
}

export function quartersDateRange(quarters) {
    const list = effectiveQuarters({ mikanQuarters: quarters })
    let minStart = null, maxEnd = null
    for (const q of list) {
        const r = quarterDateRange(q.year, q.season)
        if (!r) continue
        if (!minStart || r.startDate < minStart) minStart = r.startDate
        if (!maxEnd || r.endDate > maxEnd) maxEnd = r.endDate
    }
    return minStart && maxEnd ? { startDate: minStart, endDate: maxEnd } : null
}

export function mikanQuarterOptions(seasons) {
    const seen = new Set()
    const list = []
    for (const s of seasons || []) {
        if (!s?.year || !seasonLabels[s.season]) continue
        const key = `${s.year}:${s.season}`
        if (seen.has(key)) continue
        seen.add(key)
        list.push({
            key,
            year: s.year,
            season: s.season,
            current: Boolean(s.select || s.current),
            label: `${s.year} 年 · ${seasonLabels[s.season]}${s.select || s.current ? '（当季）' : ''}`
        })
    }
    return list.sort((a, b) => b.year - a.year || seasonOrder.indexOf(b.season) - seasonOrder.indexOf(a.season))
}

export function campaignScopeSummary(campaign) {
    const mode = effectiveScopeMode(campaign)
    if (mode === 'QUARTER') {
        const list = effectiveQuarters(campaign)
        if (!list.length) return '指定季度'
        if (list.length === 1) return `${list[0].year} 年 · ${list[0].season}季`
        const head = list.slice(0, 3).map(q => `${q.year}${q.season}`).join('、')
        return list.length > 3 ? `${head} 等 ${list.length} 季` : head
    }
    return campaign?.startDate && campaign?.endDate
        ? `${campaign.startDate} 至 ${campaign.endDate}`
        : '自定义时间段'
}

export function libraryLabel(libraryId) {
    if (!libraryId || libraryId === 'UNASSIGNED') return '仅订阅监测'
    if (libraryId === 'LOCAL') return '本地媒体目录'
    return `Emby · ${libraryId}`
}

export function canRetryJob(row) {
    if (!row || row.state === 'COMPLETED') return false
    return Boolean(
        row.retryable
        || ['PAUSED', 'NEEDS_REVIEW', 'CLEANUP_PENDING'].includes(row.state)
        || row.reasonCode === 'CANCEL_STOP_PENDING'
    )
}

export function canCancelJob(row) {
    if (!row) return false
    return !['INSTALLING', 'INSTALLED', 'CLEANING_OLD', 'CLEANUP_PENDING', 'COMPLETED', 'CANCELLED'].includes(row.state)
}

export function moveDimension(values, from, to) {
    const result = [...values]
    if (from < 0 || from >= result.length || to < 0 || to >= result.length) return result
    result.splice(to, 0, result.splice(from, 1)[0])
    return result
}

export function parseMappings(text) {
    return (text || '').split('\n').map(row => row.trim()).filter(Boolean).map(row => {
        const position = row.indexOf(' => ')
        if (position < 1 || !row.slice(position + 4).trim()) throw new Error('路径映射每行使用：远端根目录 => 本地根目录')
        return { remoteRoot: row.slice(0, position).trim(), localRoot: row.slice(position + 4).trim() }
    })
}

export const mappingText = values => (values || []).map(m => `${m.remoteRoot} => ${m.localRoot}`).join('\n')

export function mappingRowsToText(rows) {
    return (rows || [])
        .filter(r => r && (r.remoteRoot?.trim() || r.localRoot?.trim()))
        .map(r => `${(r.remoteRoot || '').trim()} => ${(r.localRoot || '').trim()}`)
        .join('\n')
}

export function textToMappingRows(text) {
    return (text || '').split('\n').map(row => row.trim()).filter(Boolean).map(row => {
        const idx = row.indexOf(' => ')
        if (idx < 0) return { remoteRoot: row, localRoot: '' }
        return { remoteRoot: row.slice(0, idx).trim(), localRoot: row.slice(idx + 4).trim() }
    })
}

export function bytesToGb(bytes) {
    const num = Number(bytes || 0)
    if (!Number.isFinite(num) || num <= 0) return 0
    return Math.round((num / (1024 ** 3)) * 100) / 100
}

export function gbToBytes(gb) {
    const num = Number(gb || 0)
    if (!Number.isFinite(num) || num <= 0) return 0
    return Math.round(num * (1024 ** 3))
}

export function objectToPairs(obj) {
    return Object.entries(obj || {}).map(([key, value]) => ({ key: String(key), value: String(value ?? '') }))
}

export function pairsToObject(pairs) {
    const out = {}
    for (const row of pairs || []) {
        const k = (row?.key || '').trim()
        const v = (row?.value || '').trim()
        if (k && v) out[k] = v
    }
    return out
}

export const seasonLabels = { 冬: '冬季 · 1—3 月', 春: '春季 · 4—6 月', 夏: '夏季 · 7—9 月', 秋: '秋季 · 10—12 月' }

export function quarterDateRange(year, season) {
    const months = { 冬: 1, 春: 4, 夏: 7, 秋: 10 }, month = months[season]
    if (!Number.isInteger(year) || year < 1900 || year > 2200 || !month) return null
    const startDate = `${year}-${String(month).padStart(2, '0')}-01`
    const end = new Date(Date.UTC(year, month + 2, 0))
    return { startDate, endDate: end.toISOString().slice(0, 10) }
}

export function mikanSeasonChoices(seasons, year) {
    return (seasons || []).filter(s => s.year === year && seasonLabels[s.season])
        .filter((s, i, all) => all.findIndex(other => other.season === s.season) === i)
        .sort((a, b) => ['冬', '春', '夏', '秋'].indexOf(a.season) - ['冬', '春', '夏', '秋'].indexOf(b.season))
}

export function defaultPolicy() {
    return {
        name: '当季追更 · 均衡默认',
        revision: 1,
        dimensions: ['SUBTITLES', 'GROUP', 'SOURCE', 'RESOLUTION', 'CORRECTION'],
        subtitles: ['CHS+CHT+JPN', 'CHS+JPN', 'CHS+CHT', 'CHS', 'CHT+JPN', 'CHT'],
        groups: [],
        groupTiers: [],
        groupAliases: {},
        resolutions: [1080, 2160, 720, 480],
        sources: ['BD', 'WEB', 'TV', 'DVD'],
        packaging: ['SOFT', 'EXTERNAL', 'HARD'],
        subtitleFormats: ['ASS', 'SRT', 'PGS'],
        codecs: ['HEVC', 'AV1', 'AVC'],
        bitDepths: ['10BIT', '8BIT'],
        hdrFormats: ['DV', 'HDR10+', 'HDR10', 'SDR'],
        audioCodecs: ['FLAC', 'OPUS', 'AAC', 'AC3'],
        minimumResolution: 1080,
        requireChinese: true,
        requiredLanguages: [],
        requireBilingual: false,
        allowedGroups: [],
        blockedGroups: [],
        containers: ['mkv', 'mp4', 'avi', 'webm', 'ts'],
        includeKeywords: [],
        excludeKeywords: ['60fps', '机翻'],
        minEpisodeSizeMb: null,
        maxEpisodeSizeMb: null,
        batchPreference: 'ANY'
    }
}

export function normalizePolicyForm(raw) {
    const base = defaultPolicy()
    const merged = { ...base, ...(raw || {}) }
    for (const key of ['dimensions', 'subtitles', 'groups', 'resolutions', 'sources', 'packaging', 'subtitleFormats', 'codecs', 'bitDepths', 'hdrFormats', 'audioCodecs', 'requiredLanguages', 'allowedGroups', 'blockedGroups', 'containers', 'includeKeywords', 'excludeKeywords']) {
        merged[key] = Array.isArray(merged[key]) ? [...merged[key]] : [...base[key]]
    }
    merged.groupTiers = Array.isArray(raw?.groupTiers)
        ? raw.groupTiers.map(tier => Array.isArray(tier) ? [...tier] : []).filter(t => t.length)
        : []
    merged.groupAliases = raw?.groupAliases ? { ...raw.groupAliases } : {}
    merged.batchPreference = merged.batchPreference || 'ANY'
    return merged
}

export function applyPolicyPreset(current, preset) {
    if (!preset?.policy) return current
    const next = normalizePolicyForm(JSON.parse(JSON.stringify(preset.policy)))
    if (current?.id) Object.assign(next, { id: current.id, revision: current.revision, name: current.name })
    return next
}

export function applyFansubPreference(current, groups, asTiers = false) {
    const next = normalizePolicyForm(JSON.parse(JSON.stringify(current)))
    const preferred = groups.map(group => group.name)
    if (asTiers) {
        const tier1 = groups.filter(g => g.category === '精校追更').map(g => g.name)
        const tier2 = groups.filter(g => g.category === '极速追更').map(g => g.name)
        const tier3 = groups.filter(g => g.category === 'BD收藏').map(g => g.name)
        next.groupTiers = [tier1, tier2, tier3].filter(t => t.length)
        if (!next.groupTiers.length && preferred.length) next.groupTiers = [preferred]
        next.groups = preferred
    } else {
        next.groups = [...preferred, ...next.groups.filter(name => !preferred.includes(name) && !groups.some(group => (group.aliases || []).includes(name)))]
    }
    next.groupAliases = mergeFansubAliases(next.groupAliases, groups)
    if (!next.dimensions.includes('GROUP')) next.dimensions.push('GROUP')
    return next
}

export const parameterOptions = {
    subtitles: ['CHS+CHT+JPN', 'CHS+JPN', 'CHS+CHT', 'CHS', 'CHT+JPN', 'CHT', 'JPN'],
    resolutions: [2160, 1080, 720, 480],
    sources: ['BD', 'WEB', 'TV', 'DVD'],
    packaging: ['SOFT', 'EXTERNAL', 'HARD'],
    subtitleFormats: ['ASS', 'SRT', 'PGS'],
    codecs: ['AV1', 'HEVC', 'AVC'],
    bitDepths: ['10BIT', '8BIT'],
    hdrFormats: ['DV', 'HDR10+', 'HDR10', 'SDR'],
    audioCodecs: ['FLAC', 'OPUS', 'AAC', 'AC3'],
    requiredLanguages: ['CHS', 'CHT', 'JPN'],
    containers: ['mkv', 'mp4', 'avi', 'webm', 'ts']
}

const tokenLabels = {
    CHS: '简体', CHT: '繁体', JPN: '日文',
    BD: '蓝光 BD', WEB: '网络片源', TV: '电视录播', DVD: 'DVD',
    SOFT: '内封字幕', EXTERNAL: '外挂字幕', HARD: '内嵌字幕',
    ASS: 'ASS 特效', SRT: 'SRT 文本', PGS: 'PGS 位图',
    HEVC: 'H.265 / HEVC', AVC: 'H.264 / AVC', AV1: 'AV1',
    '10BIT': '10-bit', '8BIT': '8-bit',
    DV: '杜比视界', 'HDR10+': 'HDR10+', HDR10: 'HDR10', SDR: 'SDR',
    FLAC: 'FLAC 无损', OPUS: 'Opus', AAC: 'AAC', AC3: 'AC3 / EAC3'
}

export function parameterLabel(field, value) {
    if (field === 'resolutions') return `${value}p${Number(value) === 2160 ? ' / 4K' : ''}`
    const text = String(value).split('+').map(v => tokenLabels[v] || v).join(' + ')
    return text === String(value) ? text : `${text} · ${value}`
}

export const quickExcludeChips = ['60fps', 'AI', '机翻', '生肉', 'BIG5', '720p', 'HEVC']

export const parameterPresets = [
    { id: 'chs', group: '字幕', name: '必须简体', description: '要求包含简体中文字幕。', values: { requireChinese: true, requiredLanguages: ['CHS'], requireBilingual: false } },
    { id: 'cht', group: '字幕', name: '必须繁体', description: '要求包含繁体中文字幕。', values: { requireChinese: true, requiredLanguages: ['CHT'], requireBilingual: false } },
    { id: 'dual-chinese', group: '字幕', name: '必须简繁', description: '同时包含简体与繁体字幕。', values: { requireChinese: true, requiredLanguages: ['CHS', 'CHT'], requireBilingual: false } },
    { id: 'chs-jpn', group: '字幕', name: '简日双语', description: '必须简体+日文双语同屏。', values: { requireChinese: true, requiredLanguages: ['CHS', 'JPN'], requireBilingual: true } },
    { id: 'soft-ass', group: '字幕', name: '内封 ASS 优先', description: '优先内封软字幕与 ASS 特效格式。', dimensions: ['PACKAGING', 'SUBTITLE_FORMAT'], values: { packaging: ['SOFT', 'EXTERNAL', 'HARD'], subtitleFormats: ['ASS', 'SRT', 'PGS'] } },
    { id: '1080', group: '画质', name: '1080p 优先', description: '最低 1080p，优先 1080p 再 4K。', dimension: 'RESOLUTION', values: { minimumResolution: 1080, resolutions: [1080, 2160, 720, 480] } },
    { id: '4k', group: '画质', name: '4K HDR 优先', description: '优先 2160p 与 HDR/杜比视界。', dimensions: ['RESOLUTION', 'HDR'], values: { minimumResolution: 1080, resolutions: [2160, 1080, 720, 480], hdrFormats: ['DV', 'HDR10+', 'HDR10', 'SDR'] } },
    { id: '720', group: '画质', name: '允许 720p', description: '最低 720p，优先 1080p。', dimension: 'RESOLUTION', values: { minimumResolution: 720, resolutions: [1080, 720, 2160, 480] } },
    { id: 'bd', group: '片源与编码', name: 'BD 10bit 收藏', description: 'BD > WEB，10bit HEVC + FLAC 优先。', dimensions: ['SOURCE', 'BIT_DEPTH', 'CODEC', 'AUDIO'], values: { sources: ['BD', 'WEB', 'TV', 'DVD'], bitDepths: ['10BIT', '8BIT'], codecs: ['HEVC', 'AV1', 'AVC'], audioCodecs: ['FLAC', 'OPUS', 'AAC', 'AC3'] } },
    { id: 'web', group: '片源与编码', name: 'WEB 追更优先', description: '优先网络流媒体片源。', dimension: 'SOURCE', values: { sources: ['WEB', 'BD', 'TV', 'DVD'] } },
    { id: 'hevc', group: '片源与编码', name: 'HEVC 优先', description: 'H.265 > AV1 > H.264。', dimension: 'CODEC', values: { codecs: ['HEVC', 'AV1', 'AVC'] } },
    { id: 'avc', group: '片源与编码', name: 'AVC 兼容优先', description: '优先 H.264，老设备更易直放。', dimension: 'CODEC', values: { codecs: ['AVC', 'HEVC', 'AV1'] } },
    { id: 'clean-filter', group: '过滤', name: '过滤 60fps/AI/机翻', description: '排除常见插帧、AI 超分与机翻标题。', values: { excludeKeywords: ['60fps', 'AI', '机翻'] } },
    { id: 'compact-size', group: '过滤', name: '单集 <= 1.2GB', description: '限制单集体积上限，仅允许 MKV/MP4。', values: { maxEpisodeSizeMb: 1200, containers: ['mkv', 'mp4'] } },
    { id: 'single-only', group: '过滤', name: '仅下正在连载单集', description: '拒绝全集大合集包。', values: { batchPreference: 'SINGLE_ONLY' } }
]

export function applyParameterPreset(current, preset) {
    if (!preset?.values) return current
    const next = normalizePolicyForm(JSON.parse(JSON.stringify({ ...current, ...preset.values })))
    const dims = preset.dimensions || (preset.dimension ? [preset.dimension] : [])
    for (const d of dims) {
        if (d && !next.dimensions.includes(d)) next.dimensions.push(d)
    }
    return next
}

export function mergeFansubAliases(current, groups) {
    const key = value => value.normalize('NFKC').trim().toLowerCase()
    const custom = new Set(Object.keys(current || {}).map(key))
    return {
        ...Object.fromEntries((groups || []).flatMap(g => (g.aliases || []).filter(a => !custom.has(key(a))).map(a => [a, g.name]))),
        ...(current || {})
    }
}

export function policySummaryText(policy) {
    const parts = []
    if (policy?.minimumResolution > 0) parts.push(`≥${policy.minimumResolution}p`)
    if (policy?.requireBilingual) parts.push('双语同屏')
    else if (policy?.requiredLanguages?.length) parts.push(`必须 ${policy.requiredLanguages.map(v => tokenLabels[v] || v).join('+')}`)
    else if (policy?.requireChinese) parts.push('必须中文')
    if (policy?.groupTiers?.length) parts.push(`${policy.groupTiers.length} 梯队字幕组`)
    else if (policy?.groups?.length) parts.push(`${policy.groups.length} 组优先`)
    if (policy?.excludeKeywords?.length) parts.push(`排除 ${policy.excludeKeywords.length} 词`)
    if (policy?.maxEpisodeSizeMb > 0) parts.push(`≤${policy.maxEpisodeSizeMb}MB/集`)
    return parts.join(' · ') || '通用规则'
}
