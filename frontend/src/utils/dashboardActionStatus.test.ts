import {describe,expect,it} from 'vitest';import {actionStatusLabel,actionStatusType} from './dashboardActionStatus';
describe('dashboard action status',()=>{
  it('shows daily practice pending as not started',()=>{expect(actionStatusLabel('DAILY_PRACTICE','PENDING')).toBe('待开始');expect(actionStatusType('DAILY_PRACTICE','PENDING')).toBe('warning')});
  it('shows daily practice in progress as answering',()=>{expect(actionStatusLabel('DAILY_PRACTICE','IN_PROGRESS')).toBe('作答中');expect(actionStatusType('DAILY_PRACTICE','IN_PROGRESS')).toBe('primary')});
  it('keeps leave pending as return and cancel leave',()=>{expect(actionStatusLabel('LEAVE','PENDING')).toBe('待返回／销假');expect(actionStatusType('LEAVE','PENDING')).toBe('primary')});
  it('keeps task statuses unchanged',()=>{expect(actionStatusLabel('TASK','NOT_SUBMITTED')).toBe('待提交');expect(actionStatusLabel('TASK','OVERDUE')).toBe('已逾期');expect(actionStatusType('TASK','OVERDUE')).toBe('danger');expect(actionStatusType('TASK','PENDING_REVIEW')).toBe('warning')});
  it('keeps exam statuses unchanged',()=>{expect(actionStatusLabel('EXAM','UPCOMING')).toBe('即将开始');expect(actionStatusLabel('EXAM','READY')).toBe('可参加');expect(actionStatusType('EXAM','UPCOMING')).toBe('warning')});
  it('falls back to raw status for unknown values',()=>{expect(actionStatusLabel('TASK','CANCELLED')).toBe('CANCELLED');expect(actionStatusType('TASK','CANCELLED')).toBe('primary');expect(actionStatusLabel(undefined,'PENDING')).toBe('待返回／销假')})
})
