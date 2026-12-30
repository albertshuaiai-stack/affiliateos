/** 日期时间展示（设计 §6.4：Instant 以浏览器本地时区显示 `YYYY-MM-DD HH:mm:ss`；空值显示 —）。 */
export function formatDateTime(value: string | null | undefined): string {
  if (!value) return '—';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  const pad = (part: number) => String(part).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
}

/** 大额/小数字符串展示：直接原样输出（不做前端浮点运算；金额/费率以字符串展示）。 */
export function textOrDash(value: string | number | null | undefined): string {
  if (value === null || value === undefined) return '—';
  const text = String(value).trim();
  return text === '' ? '—' : text;
}
