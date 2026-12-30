/**
 * 表单字段错误（role=alert；F2/F3 表单统一用法）。
 * 传 `id` 时由对应输入用 aria-describedby 关联（组件规范：FieldError id + aria-describedby）。
 */
export function FieldError({ id, message }: { id?: string; message?: string }) {
  if (!message) return null;
  return (
    <p id={id} role="alert" className="text-xs text-destructive">
      {message}
    </p>
  );
}
