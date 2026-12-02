import type { ButtonHTMLAttributes, ReactNode } from 'react';

export type ButtonVariant = 'primary' | 'secondary' | 'danger' | 'ghost';

interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: ButtonVariant;
  loading?: boolean;
  tooltip?: string;
  children: ReactNode;
}

export function Button({
  variant = 'primary',
  loading = false,
  disabled = false,
  tooltip,
  children,
  className = '',
  type = 'button',
  ...rest
}: ButtonProps) {
  const isDisabled = disabled || loading;
  const buttonEl = (
    <button
      type={type}
      disabled={isDisabled}
      aria-busy={loading || undefined}
      className={`btn btn-${variant} ${className}`.trim()}
      {...rest}
    >
      {loading ? <span className="spinner" aria-hidden="true" /> : null}
      <span>{children}</span>
    </button>
  );

  if (tooltip) {
    return (
      <span className="btn-wrap" title={tooltip}>
        {buttonEl}
      </span>
    );
  }

  return buttonEl;
}
