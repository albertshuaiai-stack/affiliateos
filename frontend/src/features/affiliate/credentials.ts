export interface CredentialRow {
  key: string;
  value: string;
}

export type CredentialPayloadResult =
  { ok: true; payload: Record<string, string> } | { ok: false; error: string };

/**
 * 凭证写-only 表单的载荷校验（镜像后端 NetworkAccountCredentialService 载荷限制）：
 * JSON object、≤32 个键、键名 ≤64、值 ≤4096、非空；值一律按字符串提交（后端允许 string/number/boolean）。
 * 空行（键与值都为空）忽略；凭证值不进入日志/存储/回显。
 */
export function buildCredentialsPayload(rows: CredentialRow[]): CredentialPayloadResult {
  const payload: Record<string, string> = {};
  let count = 0;
  for (const row of rows) {
    const key = row.key.trim();
    const value = row.value;
    if (key === '' && value === '') continue;
    if (key === '') return { ok: false, error: '凭证字段名不能为空' };
    if (value === '') return { ok: false, error: `「${key}」的值不能为空` };
    if (key.length > 64) return { ok: false, error: '凭证字段名最多 64 个字符' };
    if (value.length > 4096) return { ok: false, error: `「${key}」的值最多 4096 个字符` };
    if (Object.prototype.hasOwnProperty.call(payload, key)) {
      return { ok: false, error: `凭证字段名不能重复：${key}` };
    }
    payload[key] = value;
    count += 1;
  }
  if (count === 0) return { ok: false, error: '请至少填写一个凭证字段' };
  if (count > 32) return { ok: false, error: '凭证字段不能超过 32 个' };
  return { ok: true, payload };
}
