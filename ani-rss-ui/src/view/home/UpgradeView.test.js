// @vitest-environment jsdom
import { beforeEach, expect, it, vi } from 'vitest'
import { flushPromises, shallowMount } from '@vue/test-utils'
import UpgradeView from './UpgradeView.vue'

const api = vi.hoisted(() => ({ get: vi.fn(), put: vi.fn(async () => ({})), post: vi.fn(async () => ({ data: {} })), del: vi.fn(async () => ({})) }))
const message = vi.hoisted(() => ({ success: vi.fn(), warning: vi.fn(), error: vi.fn() }))
const messageBox = vi.hoisted(() => ({ confirm: vi.fn(async () => 'confirm') }))
vi.mock('@/js/api.js', () => ({ default: api }))
vi.mock('element-plus', () => ({ ElMessage: message, ElMessageBox: messageBox }))
vi.mock('@/view/custom/PageHeaderView.vue', () => ({ default: { template: '<div/>' } }))
vi.mock('@/view/custom/SettingsItem.vue', () => ({ default: { template: '<div/>' } }))

beforeEach(() => {
  vi.clearAllMocks()
  api.put.mockImplementation(async () => ({ data: {} }))
  api.post.mockImplementation(async () => ({ data: {} }))
  api.del.mockImplementation(async () => ({ data: {} }))
  messageBox.confirm.mockResolvedValue('confirm')
})

it('keeps rows and protection actions on the selected series when earlier requests finish last', async () => {
  const delayed = []
  api.get.mockImplementation(async path => {
    const id = path.match(/targetId=([AB])|targets\/([AB])\/coverage/)?.slice(1).find(Boolean)
    if (id) {
      if (id === 'A') await new Promise(resolve => delayed.push(resolve))
      const data = path.includes('/coverage') ? { id, expectedChapters: [], missingChapters: [] }
        : { items: [{ id: id + (path.includes('/versions') ? '-version' : '-release'), targetId: id, active: true }] }
      return { data }
    }
    if (path === '/api/v2/config') return { data: { upgrade: { libraryIds: [] } } }
    if (path.includes('policy-presets')) return { data: { groups: [], presets: [] } }
    return { data: [] }
  })
  const wrapper = shallowMount(UpgradeView, { global: { config: { warnHandler() {} }, stubs: { 'el-tabs': true, 'el-dialog': true } } })
  try {
    await flushPromises()
    const state = wrapper.vm.$.setupState
    const earlier = state.showCandidates({ id: 'A' })
    await state.showCandidates({ id: 'B' })
    delayed.forEach(resolve => resolve())
    await earlier
    expect(state.versionPage.items[0].id).toBe('B-version')
    expect(state.candidatePage.items[0].id).toBe('B-release')
    expect(state.targetCoverage.id).toBe('B')
    await state.protect({ id: 'A-version', targetId: 'A' }, true)
    expect(api.put).not.toHaveBeenCalled()
    await state.protect(state.versionPage.items[0], true)
    expect(api.put).toHaveBeenCalledWith('/api/v2/upgrade/versions/B-version/protection', { protectedVersion: true })
  } finally {
    wrapper.unmount()
  }
})

it('uses the edited AI connection, suppresses repeat probes and discards results for previous credentials or models', async () => {
  api.get.mockImplementation(async path => ({data: path === '/api/v2/config'
    ? {upgrade: {libraryIds: [], aiBaseUrl: 'https://fixture.example', aiApiKey: '', aiModel: '', clearAiKey: false}}
    : []}))
  const wrapper = shallowMount(UpgradeView, { global: { config: { warnHandler() {} }, stubs: { 'el-tabs': true, 'el-dialog': true } } })
  try {
    await flushPromises()
    const state = wrapper.vm.$.setupState
    state.settings.aiApiKey = 'fixture'
    let finish
    api.post.mockImplementationOnce(() => new Promise(resolve => { finish = resolve }))
    const first = state.probeAi('models')
    await state.probeAi('models')
    expect(api.post).toHaveBeenCalledTimes(1)
    expect(api.post).toHaveBeenCalledWith('/api/v2/upgrade/ai/models', {
      aiBaseUrl: 'https://fixture.example', aiApiKey: 'fixture', aiModel: '', clearAiKey: false
    }, {silent: true})
    state.settings.aiApiKey = 'replacement'
    finish({data: {data: [{id: 'stale'}]}})
    await first
    expect(state.modelRows).toEqual([])
    state.settings.aiModel = 'manual'
    api.post.mockImplementationOnce(() => new Promise(resolve => { finish = resolve }))
    const previous = state.probeAi('test')
    state.settings.aiModel = 'replacement-model'
    finish({data: {success: true, model: 'manual'}})
    await previous
    expect(state.connectionTested).toBeFalsy()
    api.post.mockResolvedValueOnce({data: {success: true, model: 'replacement-model'}})
    await state.probeAi('test')
    expect(state.connectionTested).toBe(true)
    expect(state.settings.aiApiKey).toBe('replacement')
    expect(state.detailDialog).toBe(false)
    state.settings.clearAiKey = true
    expect(state.connectionTested).toBeFalsy()
    expect(state.aiReady).toBeFalsy()
  } finally { wrapper.unmount() }
})

it('supports Route A local-first campaigns, offline quarter edits, mikanId exclusion fallback, Emby draft sync, takeover and cleanup resolution', async () => {
  api.get.mockImplementation(async path => {
    if (path === '/api/v2/config') return { data: { upgrade: { mediaSourceMode: 'LOCAL', tvRoot: 'D:\\Anime', libraryIds: [], defaultPolicyId: 'p1', embyUrl: 'http://emby:8096', embyMappings: [] } } }
    if (path.includes('/policies')) return { data: [{ id: 'p1', name: '默认规则', revision: 1, dimensions: ['SUBTITLES'] }] }
    if (path.includes('/mikan/seasons')) throw new Error('Mikan unreachable')
    if (path.includes('/mikan/exclusion-subject')) throw new Error('Subject missing')
    if (path.includes('/local/test')) return { data: { ok: true, tvRoot: { accessible: true } } }
    return { data: [] }
  })
  const wrapper = shallowMount(UpgradeView, { global: { config: { warnHandler() {} }, stubs: { 'el-tabs': true, 'el-dialog': true } } })
  try {
    await flushPromises()
    const state = wrapper.vm.$.setupState

    // 新建默认走指定季度 + 本地媒体目录（无需 Emby），无自动追当季模式
    state.newCampaign()
    await flushPromises()
    expect(state.campaignForm.scopeMode).toBe('QUARTER')
    expect(state.campaignForm.actionMode).toBe('AUTO_UPGRADE')
    expect(state.campaignForm.libraryId).toBe('LOCAL')
    expect(state.canSaveCampaign).toBe(false)

    // 取消勾选在 Bangumi ID 查询失败时仍按 mikanId 保留排除
    await state.setCampaignTitle({ mikanId: '9001', title: '新番甲' }, false)
    expect(state.campaignForm.excludedMikanIds).toContain('9001')

    // 编辑已有多季度任务且未修改季度集合时，即使 Mikan 断网仍允许保存
    state.editCampaign({ id: 'c1', name: '2026夏秋', scopeMode: 'QUARTER', catalogSource: 'MIKAN', mikanQuarters: [{ year: 2026, season: '秋' }, { year: 2026, season: '夏' }], libraryId: 'LOCAL', policyId: 'p1', revision: 2, enabled: true })
    await flushPromises()
    expect(state.seasonError).toContain('Mikan 目录暂不可用')
    expect(state.canSaveCampaign).toBe(true)

    // 删除任务走 DELETE 接口
    await state.deleteCampaign({ id: 'c1', name: '2026秋', revision: 2 })
    expect(api.del).toHaveBeenCalledWith('/api/v2/upgrade/campaigns/c1?expectedRevision=2')

    // 本地目录自检与 Emby 草稿直测/直扫
    await state.testLocalRoots()
    expect(api.get).toHaveBeenCalledWith('/api/v2/upgrade/local/test')
    state.libraryText = 'libA, libB'
    state.embyMappingText = '/media => D:\\Anime'
    await state.testEmbyDraft()
    expect(api.post).toHaveBeenCalledWith('/api/v2/upgrade/emby/test', {
      embyUrl: 'http://emby:8096', embyApiKey: '', libraryIds: ['libA', 'libB'], embyMappings: [{ remoteRoot: '/media', localRoot: 'D:\\Anime' }]
    })
    await state.syncLibraries()
    expect(api.post).toHaveBeenCalledWith('/api/v2/upgrade/emby/sync', expect.objectContaining({ libraryId: 'libA', libraryIds: ['libA', 'libB'] }))

    // 一键接管手动订阅与人工收口 CLEANUP_PENDING
    await state.takeoverTarget({ id: 't1', title: '某新番', yieldedSubscriptionId: 'ani-1' })
    expect(api.post).toHaveBeenCalledWith('/api/v2/upgrade/targets/t1/takeover', {})
    await state.resolveCleanup({ id: 'j1', state: 'CLEANUP_PENDING' }, 'KEEP_OLD')
    expect(api.post).toHaveBeenCalledWith('/api/v2/upgrade/jobs/j1/resolve-cleanup', { action: 'KEEP_OLD' })
  } finally { wrapper.unmount() }
})
