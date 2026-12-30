import { describe, expect, it } from 'vitest';
import { ApiError, isApiError, problemMessage, toProblemDetail } from './problem';

describe('problem', () => {
  it('把 ProblemDetail 响应体识别为 ProblemDetail 并保留 code', () => {
    const body = {
      type: 'about:blank',
      title: 'Conflict',
      status: 409,
      detail: 'code 已存在',
      code: 'DATA_CONFLICT',
      errors: [{ field: 'code', code: 'DUPLICATE' }],
    };
    const problem = toProblemDetail(body);
    expect(problem).not.toBeNull();
    expect(problem?.code).toBe('DATA_CONFLICT');
    expect(problem?.errors).toEqual([{ field: 'code', code: 'DUPLICATE' }]);
  });

  it('非 ProblemDetail（数组/字符串/null/无关对象）返回 null', () => {
    expect(toProblemDetail(null)).toBeNull();
    expect(toProblemDetail('oops')).toBeNull();
    expect(toProblemDetail([{ code: 'X' }])).toBeNull();
    expect(toProblemDetail({ foo: 'bar' })).toBeNull();
  });

  it('已知 code 使用集中维护的中文文案', () => {
    expect(problemMessage('WORKSPACE_ACCESS_DENIED', 403)).toBe(
      '你没有访问该资源或执行该操作的权限',
    );
    expect(problemMessage('INVALID_CREDENTIALS', 401)).toBe('邮箱或密码错误');
    // 4.3 Affiliate（F2）
    expect(problemMessage('INVALID_AFFILIATE_STATE', 409)).toBe(
      '资源当前状态不允许该操作，请刷新后重试',
    );
    expect(problemMessage('COMMISSION_RULE_OVERLAP', 409)).toBe(
      '佣金规则的生效期间与现有 ACTIVE 规则重叠',
    );
  });

  it('未知 code 时 4xx 用 detail 兜底，5xx 不暴露 detail', () => {
    expect(problemMessage('SOME_NEW_CODE', 400, '名称不能为空')).toBe('名称不能为空');
    expect(problemMessage(undefined, 500, 'java.lang.NullPointerException')).toBe(
      '服务器内部错误，请稍后重试',
    );
    expect(problemMessage(undefined, 503, 'db down')).toBe('服务暂不可用，请稍后重试');
  });

  it('ApiError 携带 status/code/fields，且可被 isApiError 识别', () => {
    const error = new ApiError({
      status: 400,
      code: 'VALIDATION_FAILED',
      message: '输入内容有误',
      fields: [{ field: 'name', code: 'REQUIRED' }],
    });
    expect(isApiError(error)).toBe(true);
    expect(isApiError(new Error('x'))).toBe(false);
    expect(error.status).toBe(400);
    expect(error.code).toBe('VALIDATION_FAILED');
    expect(error.fields).toHaveLength(1);
  });
});
