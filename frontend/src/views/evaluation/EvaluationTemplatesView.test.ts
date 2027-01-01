import {describe, expect, it} from 'vitest'
import {readFileSync} from 'node:fs'
import {fileURLToPath} from 'node:url'

/**
 * 文案回归：模板只决定维度与权重，具体考试场次/任务成果在「生成方案」时按本场选择，
 * 所以界面不应再出现「重点考试」「重点成果」这类暗示优先级的老措辞。
 */
const source = readFileSync(fileURLToPath(new URL('./EvaluationTemplatesView.vue', import.meta.url)), 'utf-8')

describe('模板与方案职责拆分后的文案', () => {
  it('不再出现重点考试 / 重点成果', () => {
    expect(source).not.toContain('重点考试')
    expect(source).not.toContain('重点成果')
    expect(source).not.toContain('重点任务')
    expect(source).not.toContain('重点项目')
  })

  it('入口与标题改为生成方案，并带方案名称与按维度条件展示的配置区', () => {
    expect(source).toContain('生成方案')
    expect(source).toContain('生成并发布')
    expect(source).toContain('方案名称')
    expect(source).toContain('application.template.exam_enabled')
    expect(source).toContain('application.template.task_enabled')
    expect(source).toContain('application.template.qualitative_enabled')
  })

  it('方案列表展示方案名称，老方案回显未命名方案', () => {
    expect(source).toContain("label=\"方案名称\"")
    expect(source).toContain("s.row.name||'未命名方案'")
  })

  it('模板编辑器不再有考试场次/任务成果/推送角色/k/加减分上限入口', () => {
    expect(source).not.toContain('旧版预填')
    expect(source).not.toContain('addSourceWeight')
    expect(source).not.toContain('editor.examSourceWeights')
    expect(source).not.toContain('editor.taskSourceWeights')
    expect(source).not.toContain('v-model="editor.qualitativeAdjustK"')
    expect(source).not.toContain('v-model="editor.quarterBonusCap"')
    expect(source).not.toContain('v-model="editor.bonusCap"')
    expect(source).not.toContain('toggleQualitativeRole')
  })

  it('模板页与生成方案共用同一个定性评价组件，生成方案时才带推送角色与 k', () => {
    expect(source).toContain("import QualitativeConfigEditor from '@/components/evaluation/QualitativeConfigEditor.vue'")
    expect(source).toContain('<QualitativeConfigEditor :dimensions="editor.qualitativeDimensions"')
    expect(source).toContain('<QualitativeConfigEditor :dimensions="application.qualitativeDimensions"')
    expect(source).toContain('show-roles')
    expect(source).toContain(':roles="application.qualitativeRoles"')
    expect(source).toContain('tagEnabled:Boolean(x.tagEnabled)')
  })
})
