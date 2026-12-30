import {describe,expect,it} from 'vitest';import {readFileSync} from 'node:fs';import {fileURLToPath} from 'node:url';import {actionStatusLabel,actionStatusType} from './dashboardActionStatus';
const dashboardView=readFileSync(fileURLToPath(new URL('../views/DashboardView.vue',import.meta.url)),'utf8');
describe('dashboard action status',()=>{
  it('shows daily practice pending as not started',()=>{expect(actionStatusLabel('DAILY_PRACTICE','PENDING')).toBe('待开始');expect(actionStatusType('DAILY_PRACTICE','PENDING')).toBe('warning')});
  it('shows daily practice in progress as answering',()=>{expect(actionStatusLabel('DAILY_PRACTICE','IN_PROGRESS')).toBe('作答中');expect(actionStatusType('DAILY_PRACTICE','IN_PROGRESS')).toBe('primary')});
  it('keeps leave pending as return and cancel leave',()=>{expect(actionStatusLabel('LEAVE','PENDING')).toBe('待返回／销假');expect(actionStatusType('LEAVE','PENDING')).toBe('primary')});
  it('keeps leave overdue unchanged',()=>{expect(actionStatusLabel('LEAVE','OVERDUE')).toBe('已逾期');expect(actionStatusType('LEAVE','OVERDUE')).toBe('danger')});
  it('keeps task statuses unchanged',()=>{expect(actionStatusLabel('TASK','NOT_SUBMITTED')).toBe('待提交');expect(actionStatusType('TASK','NOT_SUBMITTED')).toBe('primary');expect(actionStatusLabel('TASK','OVERDUE')).toBe('已逾期');expect(actionStatusType('TASK','OVERDUE')).toBe('danger');expect(actionStatusType('TASK','PENDING_REVIEW')).toBe('warning')});
  it('keeps returned status unchanged',()=>{expect(actionStatusLabel('TASK','RETURNED')).toBe('需修改');expect(actionStatusType('TASK','RETURNED')).toBe('danger')});
  it('keeps exam statuses unchanged',()=>{expect(actionStatusLabel('EXAM','UPCOMING')).toBe('即将开始');expect(actionStatusType('EXAM','UPCOMING')).toBe('warning');expect(actionStatusLabel('EXAM','READY')).toBe('可参加');expect(actionStatusLabel('EXAM','IN_PROGRESS')).toBe('进行中');expect(actionStatusType('EXAM','IN_PROGRESS')).toBe('primary')});
  it('falls back to raw status for unknown values',()=>{expect(actionStatusLabel('TASK','CANCELLED')).toBe('CANCELLED');expect(actionStatusType('TASK','CANCELLED')).toBe('primary');expect(actionStatusLabel(undefined,'PENDING')).toBe('待返回／销假')});
  it('passes type before status at the dashboard call site',()=>{
    expect(dashboardView).toContain('actionStatusType(item.type,item.status)');
    expect(dashboardView).toContain('actionStatusLabel(item.type,item.status)');
    expect(dashboardView).not.toContain('actionStatusType(item.status,item.type)');
    expect(dashboardView).not.toContain('actionStatusLabel(item.status,item.type)')
  })
})
