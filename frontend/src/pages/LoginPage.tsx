import { useRef, useState } from 'react';
import type { FormEvent } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { ApiClientError } from '../api/client';
import { Button } from '../components/Button';
import { InvoicesIcon } from '../components/Icons';
import { PasswordInput, TextInput } from '../components/Input';
import { ErrorBanner, useToast } from '../components/StateBlocks';
import { useAuth } from '../hooks/useAuth';

const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

export function LoginPage() {
  const { login } = useAuth();
  const { showToast } = useToast();
  const navigate = useNavigate();
  const location = useLocation();
  const from = (location.state as { from?: string } | null)?.from;

  const emailRef = useRef<HTMLInputElement>(null);
  const passwordRef = useRef<HTMLInputElement>(null);

  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [emailError, setEmailError] = useState<string | null>(null);
  const [passwordError, setPasswordError] = useState<string | null>(null);
  const [formError, setFormError] = useState<string | null>(null);
  const [networkError, setNetworkError] = useState<string | null>(null);
  const [traceId, setTraceId] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const validateEmail = (val: string): string | null => {
    const trimmed = val.trim();
    if (!trimmed) return 'Email is required.';
    if (!EMAIL_PATTERN.test(trimmed)) return 'Enter a valid email address.';
    return null;
  };

  const validatePassword = (val: string): string | null => {
    if (!val) return 'Password is required.';
    return null;
  };

  const submitLogin = async () => {
    const nextEmailErr = validateEmail(email);
    const nextPassErr = validatePassword(password);
    setEmailError(nextEmailErr);
    setPasswordError(nextPassErr);
    setFormError(null);
    setNetworkError(null);
    setTraceId(null);

    if (nextEmailErr) {
      emailRef.current?.focus();
      return;
    }
    if (nextPassErr) {
      passwordRef.current?.focus();
      return;
    }

    setSubmitting(true);
    try {
      await login(email.trim(), password);
      const target =
        from && from.startsWith('/') && !from.startsWith('//') && !/[\s\\]/.test(from)
          ? from
          : '/';
      navigate(target, { replace: true });
    } catch (err) {
      if (err instanceof ApiClientError) {
        if (err.isNetworkError || err.status >= 500) {
          setNetworkError(err.message);
          setTraceId(err.traceId);
          showToast('error', err.message);
        } else if (err.status === 423 || err.code === 'ACCOUNT_LOCKED') {
          const msg = 'Too many attempts. Try again in 15 minutes.';
          setFormError(msg);
          showToast('error', msg);
        } else {
          const msg = 'Email or password is incorrect.';
          setFormError(msg);
          showToast('error', msg);
        }
      } else {
        const msg = 'Unable to sign in right now. Please try again.';
        setNetworkError(msg);
        showToast('error', msg);
      }
    } finally {
      setSubmitting(false);
    }
  };

  const handleSubmit = (event: FormEvent) => {
    event.preventDefault();
    void submitLogin();
  };

  return (
    <main className="auth-page">
      <div className="card card-lg auth-card">
        <div className="auth-brand-row">
          <span className="brand-mark" aria-hidden="true">
            <InvoicesIcon size={18} />
          </span>
          <div>
            <div className="brand-title">Invoice Agent</div>
            <div className="auth-brand-sub">Automated invoice &amp; expense workspace</div>
          </div>
        </div>

        <div className="stack-sm">
          <h1 className="h1">Log in</h1>
          <p className="text-muted">Sign in to manage and review invoices.</p>
        </div>

        {networkError ? (
          <ErrorBanner message={networkError} traceId={traceId} onRetry={() => void submitLogin()} />
        ) : null}

        {formError ? (
          <div className="banner banner-error" role="alert">
            <span>{formError}</span>
          </div>
        ) : null}

        <form className="stack" onSubmit={handleSubmit} noValidate>
          <TextInput
            ref={emailRef}
            label="Email"
            requiredLabel
            type="email"
            autoComplete="email"
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            onBlur={() => setEmailError(validateEmail(email))}
            error={emailError}
          />

          <PasswordInput
            ref={passwordRef}
            label="Password"
            requiredLabel
            autoComplete="current-password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            onBlur={() => setPasswordError(validatePassword(password))}
            error={passwordError}
          />

          <Button type="submit" variant="primary" loading={submitting}>
            Log in
          </Button>
        </form>

        <p className="text-muted">
          Need an account? <Link to="/register">Register</Link>
        </p>
      </div>
    </main>
  );
}
