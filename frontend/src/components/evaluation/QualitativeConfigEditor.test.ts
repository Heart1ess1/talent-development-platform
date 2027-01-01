import {describe,expect,it} from 'vitest'
import source from './QualitativeConfigEditor.vue?raw'

describe('定性评价配置组件（模板页与生成方案共用）',()=>{
  it('推送角色按表格布局：左列角色、右列从属的“兼打画像标签”开关',()=>{
    expect(source).toContain('<span>推送角色</span>')
    expect(source).toContain('<span class="qualitative-tag-column">含画像标签</span>')
    expect(source).toContain('兼打画像标签')
    expect(source).toContain('class="qualitative-role-tags"')
    expect(source).toContain('role in qualitativePushRoles')
  })

  it('未勾选的角色，标签开关置灰且整行淡化',()=>{
    expect(source).toContain(':disabled="!selected(role.code)"')
    expect(source).toContain(':class="{inactive:!selected(role.code)}"')
  })

  it('四维子权重与 k 用普通数字输入框，不带加减按钮',()=>{
    expect(source).toContain(':controls="false"')
    expect(source).not.toContain('controls-position="right"')
    expect(source).toContain('四维子权重合计')
  })

  it('标签只做展示不计分，说明文案保留',()=>{
    expect(source).toContain('标签只进画像展示，不计分')
  })
})
