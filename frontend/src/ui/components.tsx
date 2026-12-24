// The shared building blocks. Kept in one module because each is small; anything with real behaviour (dialogs,
// toasts, query states) has its own file.
import {
  useId,
  type ButtonHTMLAttributes,
  type InputHTMLAttributes,
  type ReactNode,
  type SelectHTMLAttributes,
  type ComponentProps,
} from "react";
import { Link } from "react-router";
import { IconAlert, IconCheck, IconInfo, IconSearch } from "./icons";
import { CountUp } from "./motion";

type Variant = "primary" | "secondary" | "ghost" | "danger";

export function Button({
  variant = "secondary",
  size,
  busy = false,
  icon,
  children,
  className,
  disabled,
  ...rest
}: ButtonHTMLAttributes<HTMLButtonElement> & {
  variant?: Variant | undefined;
  size?: "sm" | undefined;
  busy?: boolean | undefined;
  icon?: ReactNode | undefined;
}) {
  return (
    <button
      type="button"
      className={["btn", `btn-${variant}`, size === "sm" && "btn-sm", className].filter(Boolean).join(" ")}
      disabled={disabled || busy}
      aria-busy={busy || undefined}
      {...rest}
    >
      {busy ? <span className="spinner" aria-hidden="true" /> : icon}
      {children}
    </button>
  );
}

export function ButtonLink({
  to,
  variant = "secondary",
  size,
  icon,
  children,
}: {
  to: string;
  variant?: Variant | undefined;
  size?: "sm" | undefined;
  icon?: ReactNode | undefined;
  children: ReactNode;
}) {
  return (
    <Link to={to} className={["btn", `btn-${variant}`, size === "sm" && "btn-sm"].filter(Boolean).join(" ")}>
      {icon}
      {children}
    </Link>
  );
}

export function IconButton({
  label,
  children,
  className,
  ...rest
}: ButtonHTMLAttributes<HTMLButtonElement> & { label: string }) {
  return (
    <button
      type="button"
      className={["btn btn-ghost btn-icon", className].filter(Boolean).join(" ")}
      aria-label={label}
      title={label}
      {...rest}
    >
      {children}
    </button>
  );
}

/** Label, control, hint and error, wired together with ids so screen readers announce all of them. */
export function Field({
  label,
  hint,
  error,
  optional,
  children,
  className,
  id: fixedId,
}: {
  id?: string | undefined;
  label: string;
  hint?: ReactNode | undefined;
  error?: string | undefined;
  optional?: boolean | undefined;
  className?: string | undefined;
  children: (props: { id: string; "aria-describedby"?: string; "aria-invalid"?: boolean }) => ReactNode;
}) {
  const generated = useId();
  const id = fixedId ?? generated;
  const hintId = hint ? `${id}-hint` : undefined;
  const errorId = error ? `${id}-error` : undefined;
  const describedBy = [errorId, hintId].filter(Boolean).join(" ") || undefined;
  return (
    <div className={["field", className].filter(Boolean).join(" ")}>
      <label htmlFor={id}>
        {label}
        {optional && <span className="optional"> (optional)</span>}
      </label>
      {children({
        id,
        ...(describedBy ? { "aria-describedby": describedBy } : {}),
        ...(error ? { "aria-invalid": true } : {}),
      })}
      {hint && (
        <span id={hintId} className="hint">
          {hint}
        </span>
      )}
      {error && (
        <span id={errorId} className="error">
          <IconAlert size={14} />
          {error}
        </span>
      )}
    </div>
  );
}

export const Input = (props: InputHTMLAttributes<HTMLInputElement>) => <input className="input" {...props} />;
export const Select = (props: SelectHTMLAttributes<HTMLSelectElement>) => <select className="select" {...props} />;
export const Textarea = (props: ComponentProps<"textarea">) => (
  <textarea className="textarea" {...props} />
);

export function SearchInput({ label, ...props }: InputHTMLAttributes<HTMLInputElement> & { label: string }) {
  return (
    <div className="search">
      <IconSearch size={16} />
      <input className="input" type="search" aria-label={label} autoComplete="off" {...props} />
    </div>
  );
}

export type Tone = "ok" | "info" | "warn" | "danger" | "neutral" | "accent";

export function Badge({ tone = "neutral", icon, children }: { tone?: Tone; icon?: ReactNode; children: ReactNode }) {
  return (
    <span className="badge" data-tone={tone}>
      {icon}
      {children}
    </span>
  );
}

export function Alert({
  tone = "info",
  title,
  children,
  action,
}: {
  tone?: "info" | "warn" | "danger" | "ok" | undefined;
  title?: ReactNode | undefined;
  children?: ReactNode | undefined;
  action?: ReactNode | undefined;
}) {
  const icon = tone === "ok" ? <IconCheck /> : tone === "info" ? <IconInfo /> : <IconAlert />;
  return (
    <div className="alert" data-tone={tone} role={tone === "danger" || tone === "warn" ? "alert" : undefined}>
      {icon}
      <div className="alert-body">
        {title && <div className="alert-title">{title}</div>}
        {children && <div>{children}</div>}
        {action && <div className="row">{action}</div>}
      </div>
    </div>
  );
}

export function PageHeader({
  title,
  description,
  actions,
  breadcrumb,
}: {
  title: ReactNode;
  description?: ReactNode | undefined;
  actions?: ReactNode | undefined;
  breadcrumb?: ReactNode | undefined;
}) {
  return (
    <header className="page-header">
      <div className="titles">
        {breadcrumb && <nav className="breadcrumb" aria-label="Breadcrumb">{breadcrumb}</nav>}
        <h1>{title}</h1>
        {description && <p className="muted">{description}</p>}
      </div>
      {actions && <div className="actions">{actions}</div>}
    </header>
  );
}

export function Panel({
  title,
  description,
  actions,
  children,
  footer,
  flush,
  headingLevel = 2,
  id,
}: {
  title?: ReactNode | undefined;
  description?: ReactNode | undefined;
  actions?: ReactNode | undefined;
  children: ReactNode;
  footer?: ReactNode | undefined;
  flush?: boolean | undefined;
  headingLevel?: 2 | 3 | undefined;
  id?: string | undefined;
}) {
  const Heading = headingLevel === 2 ? "h2" : "h3";
  const headingId = useId();
  return (
    <section className="panel" aria-labelledby={title ? headingId : undefined} id={id}>
      {title && (
        <div className="panel-header">
          <div className="stack-sm" style={{ gap: 2 }}>
            <Heading id={headingId}>{title}</Heading>
            {description && <p>{description}</p>}
          </div>
          {actions && <div className="row">{actions}</div>}
        </div>
      )}
      <div className={flush ? "panel-body flush" : "panel-body"}>{children}</div>
      {footer && <div className="panel-footer">{footer}</div>}
    </section>
  );
}

export function EmptyState({
  icon,
  title,
  children,
  action,
  compact,
}: {
  icon?: ReactNode | undefined;
  title: string;
  children?: ReactNode | undefined;
  action?: ReactNode | undefined;
  compact?: boolean | undefined;
}) {
  return (
    <div className={compact ? "state compact" : "state"}>
      {icon}
      <h3>{title}</h3>
      {children && <p>{children}</p>}
      {action}
    </div>
  );
}

export function Skeleton({ height = 16, width = "100%" }: { height?: number | string | undefined; width?: number | string | undefined }) {
  return <div className="skeleton" style={{ height, width }} aria-hidden="true" />;
}

export function LoadingBlock({ label = "Loading", rows = 4 }: { label?: string | undefined; rows?: number | undefined }) {
  return (
    <div className="stack-sm" role="status" aria-live="polite" style={{ padding: "var(--space-5)" }}>
      <span className="visually-hidden">{label}…</span>
      {Array.from({ length: rows }, (_, i) => (
        <Skeleton key={i} height={18} width={`${92 - i * 9}%`} />
      ))}
    </div>
  );
}

export function Segmented<T extends string>({
  label,
  value,
  options,
  onChange,
}: {
  label: string;
  value: T;
  options: { value: T; label: string }[];
  onChange: (value: T) => void;
}) {
  return (
    <div className="segmented" role="group" aria-label={label}>
      {options.map((o) => (
        <button key={o.value} type="button" aria-pressed={o.value === value} onClick={() => onChange(o.value)}>
          {o.label}
        </button>
      ))}
    </div>
  );
}

export function Figure({
  label,
  value,
  note,
  tone,
}: {
  label: string;
  value: ReactNode;
  note?: ReactNode | undefined;
  tone?: "danger" | "warn" | undefined;
}) {
  return (
    <div className="figure" data-tone={tone} data-zero={value === 0 || undefined}>
      <dt>{label}</dt>
      <dd>
        {typeof value === "number" ? <CountUp value={value} /> : value}
        {note && <span className="note">{note}</span>}
      </dd>
    </div>
  );
}
