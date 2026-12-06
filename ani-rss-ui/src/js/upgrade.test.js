import {describe, expect, it} from 'vitest'
import {
    defaultPolicy, mappingText, moveDimension, parseMappings, quarterDateRange, mikanSeasonChoices,
    applyPolicyPreset, applyFansubPreference, applyParameterPreset, parameterPresets, mergeFansubAliases,
    parameterLabel, effectiveScopeMode, effectiveActionMode, campaignScopeSummary, libraryLabel, canRetryJob, canCancelJob,
    bytesToGb, gbToBytes, mappingRowsToText, textToMappingRows, objectToPairs, pairsToObject, targetStatusGroup, policySummaryText,
    effectiveQuarters, quartersDateRange, mikanQuarterOptions
} from './upgrade.js'
describe('upgrade settings and rule controls', () => {
    it('applies a full preset to a draft while preserving the existing identity and revision', () => {
        const current = {...defaultPolicy(), id: 'saved', revision: 9, name: '我的规则', minimumResolution: 720}
        const preset = {policy: {...defaultPolicy(), name: '预设', minimumResolution: 1080, requiredLanguages: ['CHS']}}
        const result = applyPolicyPreset(current, preset)
        expect(result).toMatchObject({id: 'saved', revision: 9, name: '我的规则', minimumResolution: 1080, requiredLanguages: ['CHS']})
        result.groups.push('edited')
        expect(current.minimumResolution).toBe(720)
        expect(preset.policy.groups).toEqual([])
        expect(applyPolicyPreset(defaultPolicy(), preset).name).toBe('预设')
    })
    it('inserts preferred groups ahead of custom fallbacks and preserves custom aliases', () => {
        const current = {...defaultPolicy(), groups: ['桜都', '后备组'], groupAliases: {Custom: '后备组'}}
        const groups = [{name: '桜都字幕组', aliases: ['桜都']}, {name: 'SweetSub', aliases: []}]
        const result = applyFansubPreference(current, groups)
        expect(result.groups).toEqual(['桜都字幕组', 'SweetSub', '后备组'])
        expect(result.groupAliases).toEqual({'桜都': '桜都字幕组', Custom: '后备组'})
        expect(current.groups).toEqual(['桜都', '后备组'])
    })
    it('applies parameter chips without resetting unrelated restrictions or dimension priority', () => {
        const current = {...defaultPolicy(), id:'saved', revision:4, groups:['Custom'], blockedGroups:['Blocked'], requiredLanguages:['CHT']}
        const next = applyParameterPreset(current, parameterPresets.find(p => p.id === 'hevc'))
        expect(next).toMatchObject({id:'saved', revision:4, groups:['Custom'], blockedGroups:['Blocked'], requiredLanguages:['CHT'], codecs:['HEVC','AV1','AVC']})
        expect(next.dimensions).toEqual([...current.dimensions, 'CODEC'])
        expect(applyParameterPreset(next, parameterPresets.find(p => p.id === 'avc')).dimensions).toEqual(next.dimensions)
        next.groups.push('draft')
        expect(current.groups).toEqual(['Custom'])
        expect(parameterLabel('packaging', 'SOFT')).toContain('内封')
        expect(parameterLabel('resolutions', 2160)).toContain('4K')
        expect(mergeFansubAliases({'ｄｍｇ':'Custom'}, [{name:'动漫国字幕组', aliases:['DMG','動漫國']}])).toEqual({'ｄｍｇ':'Custom', '動漫國':'动漫国字幕组'})
    })
    it('derives whole quarter dates including leap years without local timezone drift', () => {
        expect(quarterDateRange(2024, '冬')).toEqual({startDate: '2024-01-01', endDate: '2024-03-31'})
        expect(quarterDateRange(2024, '春')).toEqual({startDate: '2024-04-01', endDate: '2024-06-30'})
        expect(quarterDateRange(2026, '秋')).toEqual({startDate: '2026-10-01', endDate: '2026-12-31'})
        expect(quarterDateRange(null, '冬')).toBeNull()
        expect(quarterDateRange(2026, 'Q4')).toBeNull()
    })
    it('offers only quarters present in the upstream menu and deduplicates them', () => {
        const menu = [{year: 2013, season: '秋'}, {year: 2012, season: '春'}, {year: 2013, season: '秋'}]
        expect(mikanSeasonChoices(menu, 2013)).toEqual([{year: 2013, season: '秋'}])
        expect(mikanSeasonChoices(menu, 2014)).toEqual([])
        expect(menu).toHaveLength(3)
    })
    it('moves dimensions without mutating the saved policy', () => {
        const values = ['SUBTITLES', 'GROUP', 'RESOLUTION']
        expect(moveDimension(values, 2, 0)).toEqual(['RESOLUTION', 'SUBTITLES', 'GROUP'])
        expect(values).toEqual(['SUBTITLES', 'GROUP', 'RESOLUTION'])
        expect(moveDimension(values, -1, 0)).toEqual(values)
    })
    it('round trips Windows UNC and Linux mappings literally', () => {
        const mappings = [{remoteRoot: '/media', localRoot: 'D:\\Media'}, {remoteRoot: '\\\\nas\\share', localRoot: 'Z:\\share'}]
        expect(parseMappings(mappingText(mappings))).toEqual(mappings)
        expect(() => parseMappings('/media = D:\\Media')).toThrow()
        expect(() => parseMappings('/media => ')).toThrow()
    })
    it('exposes all operational defaults without sharing mutable arrays', () => {
        const first = defaultPolicy(), second = defaultPolicy()
        expect(first.dimensions).toEqual(['SUBTITLES', 'GROUP', 'SOURCE', 'RESOLUTION', 'CORRECTION'])
        expect(first.minimumResolution).toBe(1080)
        expect(first.requireChinese).toBe(true)
        expect(first.groups).toEqual([])
        expect(first.groupTiers).toEqual([])
        first.groups.push('A')
        expect(second.groups).toEqual([])
    })
    it('supports tiered fansub preferences, GB conversion, visual mappings, status grouping and policy summaries', () => {
        const tiered = applyFansubPreference(defaultPolicy(), [
            {name: '桜都字幕组', aliases: ['桜都'], category: '精校追更'},
            {name: 'ANi', aliases: [], category: '极速追更'},
            {name: 'VCB-Studio', aliases: ['VCB'], category: 'BD收藏'}
        ], true)
        expect(tiered.groupTiers).toEqual([['桜都字幕组'], ['ANi'], ['VCB-Studio']])
        expect(tiered.groupAliases['桜都']).toBe('桜都字幕组')
        expect(bytesToGb(gbToBytes(2.5))).toBe(2.5)
        expect(mappingRowsToText(textToMappingRows('/a => D:\\A\n/b => D:\\B'))).toBe('/a => D:\\A\n/b => D:\\B')
        expect(pairsToObject(objectToPairs({'2:1': '13'}))).toEqual({'2:1': '13'})
        expect(targetStatusGroup({excluded: true})).toBe('EXCLUDED')
        expect(targetStatusGroup({yieldedSubscriptionId: 's1'})).toBe('YIELDED')
        expect(targetStatusGroup({state: 'NEEDS_REVIEW'})).toBe('ATTENTION')
        expect(policySummaryText(tiered)).toContain('≥1080p')
        expect(policySummaryText(tiered)).toContain('3 梯队字幕组')
    })
    it('derives Route A scope/action labels, local library label, and backend-aligned job button guards', () => {
        expect(effectiveScopeMode({catalogSource: 'MIKAN'})).toBe('QUARTER')
        expect(effectiveScopeMode({catalogSource: 'DATE'})).toBe('DATE_RANGE')
        expect(effectiveScopeMode({scopeMode: 'QUARTER'})).toBe('QUARTER')
        expect(effectiveActionMode({})).toBe('AUTO_UPGRADE')
        expect(campaignScopeSummary({scopeMode: 'QUARTER', mikanYear: 2026, mikanSeason: '秋'})).toBe('2026 年 · 秋季')
        expect(campaignScopeSummary({scopeMode: 'QUARTER', mikanQuarters: [{year: 2026, season: '夏'}, {year: 2026, season: '秋'}]})).toBe('2026秋、2026夏')
        expect(campaignScopeSummary({scopeMode: 'DATE_RANGE', startDate: '2024-01-01', endDate: '2024-12-31'})).toBe('2024-01-01 至 2024-12-31')
        expect(effectiveQuarters({mikanQuarters: [{year: 2026, season: '春'}, {year: 2026, season: '秋'}, {year: 2026, season: '春'}]})).toEqual([{year: 2026, season: '秋'}, {year: 2026, season: '春'}])
        expect(quartersDateRange([{year: 2026, season: '春'}, {year: 2026, season: '秋'}])).toEqual({startDate: '2026-04-01', endDate: '2026-12-31'})
        expect(mikanQuarterOptions([{year: 2026, season: '夏'}, {year: 2026, season: '秋', select: true}]).map(o => o.key)).toEqual(['2026:秋', '2026:夏'])
        expect(libraryLabel('LOCAL')).toBe('本地媒体目录')
        expect(libraryLabel('UNASSIGNED')).toBe('仅订阅监测')
        expect(canRetryJob({state: 'NEEDS_REVIEW', retryable: false})).toBe(true)
        expect(canRetryJob({state: 'PAUSED', retryable: false})).toBe(true)
        expect(canRetryJob({state: 'COMPLETED', retryable: true})).toBe(false)
        expect(canCancelJob({state: 'VERIFYING'})).toBe(true)
        expect(canCancelJob({state: 'READY_TO_COMMIT'})).toBe(true)
        expect(canCancelJob({state: 'INSTALLING'})).toBe(false)
        expect(canCancelJob({state: 'CLEANUP_PENDING'})).toBe(false)
    })
})
