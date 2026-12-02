import { forwardRef, useId, useState } from 'react';
import type { InputHTMLAttributes, SelectHTMLAttributes, ReactNode } from 'react';
import { EyeIcon, EyeOffIcon } from './Icons';

interface TextInputProps extends InputHTMLAttributes<HTMLInputElement> {
  label: string;
  requiredLabel?: boolean;
  helperText?: string;
  error?: string | null;
  lowConfidence?: boolean;
}

export const TextInput = forwardRef<HTMLInputElement, TextInputProps>(function TextInput(
  {
    label,
    requiredLabel = false,
    helperText,
    error,
    lowConfidence = false,
    id,
    className = '',
    ...rest
  },
  ref
) {
  const generatedId = useId();
  const inputId = id ?? generatedId;
  const descId = `${inputId}-desc`;
  const stateClass = error
    ? 'input-error'
    : lowConfidence
      ? 'input-warning'
      : '';

  return (
    <div className="field">
      <label className="field-label" htmlFor={inputId}>
        {label}
        {requiredLabel ? ' (required)' : ''}
      </label>
      <input
        ref={ref}
        id={inputId}
        aria-invalid={Boolean(error) || undefined}
        aria-describedby={error || helperText ? descId : undefined}
        className={`input ${stateClass} ${className}`.trim()}
        {...rest}
      />
      {error ? (
        <span id={descId} className="field-error" role="alert">
          {error}
        </span>
      ) : helperText ? (
        <span id={descId} className="field-helper">
          {helperText}
        </span>
      ) : null}
    </div>
  );
});

export const PasswordInput = forwardRef<HTMLInputElement, Omit<TextInputProps, 'type'>>(
  function PasswordInput(
    {
      label,
      requiredLabel = false,
      helperText,
      error,
      lowConfidence = false,
      id,
      className = '',
      ...rest
    },
    ref
  ) {
    const [revealed, setRevealed] = useState(false);
    const generatedId = useId();
    const inputId = id ?? generatedId;
    const descId = `${inputId}-desc`;
    const stateClass = error
      ? 'input-error'
      : lowConfidence
        ? 'input-warning'
        : '';

    return (
      <div className="field">
        <label className="field-label" htmlFor={inputId}>
          {label}
          {requiredLabel ? ' (required)' : ''}
        </label>
        <div className="password-field-wrap">
          <input
            ref={ref}
            id={inputId}
            type={revealed ? 'text' : 'password'}
            aria-invalid={Boolean(error) || undefined}
            aria-describedby={error || helperText ? descId : undefined}
            className={`input ${stateClass} ${className}`.trim()}
            {...rest}
          />
          <button
            type="button"
            className="password-toggle-btn"
            aria-pressed={revealed}
            aria-label={revealed ? 'Hide entered text' : 'Reveal entered text'}
            title={revealed ? 'Hide password' : 'Show password'}
            onClick={() => setRevealed((prev) => !prev)}
          >
            {revealed ? <EyeOffIcon size={16} /> : <EyeIcon size={16} />}
          </button>
        </div>
        {error ? (
          <span id={descId} className="field-error" role="alert">
            {error}
          </span>
        ) : helperText ? (
          <span id={descId} className="field-helper">
            {helperText}
          </span>
        ) : null}
      </div>
    );
  }
);

interface SelectInputProps extends SelectHTMLAttributes<HTMLSelectElement> {
  label: string;
  requiredLabel?: boolean;
  helperText?: string;
  error?: string | null;
  children: ReactNode;
}

export function SelectInput({
  label,
  requiredLabel = false,
  helperText,
  error,
  id,
  className = '',
  children,
  ...rest
}: SelectInputProps) {
  const generatedId = useId();
  const selectId = id ?? generatedId;
  const descId = `${selectId}-desc`;

  return (
    <div className="field">
      <label className="field-label" htmlFor={selectId}>
        {label}
        {requiredLabel ? ' (required)' : ''}
      </label>
      <select
        id={selectId}
        aria-invalid={Boolean(error) || undefined}
        aria-describedby={error || helperText ? descId : undefined}
        className={`select ${error ? 'input-error' : ''} ${className}`.trim()}
        {...rest}
      >
        {children}
      </select>
      {error ? (
        <span id={descId} className="field-error" role="alert">
          {error}
        </span>
      ) : helperText ? (
        <span id={descId} className="field-helper">
          {helperText}
        </span>
      ) : null}
    </div>
  );
}
