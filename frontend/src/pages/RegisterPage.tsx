import { useRef, useState } from 'react';
import type { FormEvent } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { ApiClientError } from '../api/client';
import { authApi } from '../api/endpoints';
import { Button } from '../components/Button';
import { TextInput } from '../components/Input';
import { ErrorBanner, useToast } from '../components/StateBlocks';

const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

export function RegisterPage() {
  const navigate = useNavigate();
  const { showToast } = useToast();

  const nameRef = useRef<HTMLInputElement>(null);
  const emailRef = useRef<HTMLInputElement>(null);
  const passwordRef = useRef<HTMLInputElement>(null);
  const confirmRef = useRef<HTMLInputElement>(null);

  const [fullName, setFullName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');

  const [nameError, setNameError] = useState<string | null>(null);
  const [emailError, setEmailError] = useState<string | null>(null);
  const [passwordError, setPasswordError] = useState<string | null>(null);
  const [confirmError, setConfirmError] = useState<string | null>(null);
  const [formError, setFormError] = useState<string | null>(null);
  const [networkError, setNetworkError] = useState<string | null>(null);
  const [traceId, setTraceId] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const validateName = (val: string): string | null => {
    const trimmed = val.trim();
    if (!trimmed) return 'Full name is required.';
    if (trimmed.length < 2 || trimmed.length > 120) {
      return 'Full name must be between 2 and 120 characters.';
    }
    return null;
  };

  const validateEmail = (val: string): string | null => {
    const trimmed = val.trim();
    if (!trimmed) return 'Email is required.';
    if (!EMAIL_PATTERN.test(trimmed)) return 'Enter a valid email address.';
    return null;
  };

  const validatePassword = (val: string): string | null => {
    if (val.length < 10 || val.length > 128) {
      return 'Password must be at least 10 characters.';
    }
    return null;
  };

  const validateConfirm = (val: string, pass: string): string | null => {
    if (!val) return 'Please confirm your password.';
    if (val !== pass) return 'Passwords do not match.';
    return null;
  };

  const submitRegister = async () => {
    const nextNameErr = validateName(fullName);
    const nextEmailErr = validateEmail(email);
    const nextPassErr = validatePassword(password);
    const nextConfirmErr = validateConfirm(confirmPassword, password);

    setNameError(nextNameErr);
    setEmailError(nextEmailErr);
    setPasswordError(nextPassErr);
    setConfirmError(nextConfirmErr);
    setFormError(null);
    setNetworkError(null);
    setTraceId(null);

    if (nextNameErr) {
      nameRef.current?.focus();
      return;
    }
    if (nextEmailErr) {
      emailRef.current?.focus();
      return;
    }
    if (nextPassErr) {
      passwordRef.current?.focus();
      return;
    }
    if (nextConfirmErr) {
      confirmRef.current?.focus();
      return;
    }

    setSubmitting(true);
    try {
      await authApi.register(fullName.trim(), email.trim(), password);
      showToast('success', 'Account created. Please log in.');
      navigate('/login', { replace: true });
    } catch (err) {
      if (err instanceof ApiClientError) {
        if (err.isNetworkError || err.status >= 500) {
          setNetworkError(err.message);
          setTraceId(err.traceId);
        } else {
          setFormError('Could not create account with these details.');
        }
      } else {
        setNetworkError('Unable to create account right now. Please try again.');
      }
    } finally {
      setSubmitting(false);
    }
  };

  const handleSubmit = (event: FormEvent) => {
    event.preventDefault();
    void submitRegister();
  };

  return (
    <main className="auth-page">
      <div className="card card-lg auth-card">
        <div className="stack-sm">
          <h1 className="h1">Create account</h1>
          <p className="text-muted">Register to upload and track invoices.</p>
        </div>

        {networkError ? (
          <ErrorBanner message={networkError} traceId={traceId} onRetry={() => void submitRegister()} />
        ) : null}

        {formError ? (
          <div className="banner banner-error" role="alert">
            <span>{formError}</span>
          </div>
        ) : null}

        <form className="stack" onSubmit={handleSubmit} noValidate>
          <TextInput
            ref={nameRef}
            label="Full name"
            requiredLabel
            autoComplete="name"
            value={fullName}
            onChange={(e) => setFullName(e.target.value)}
            onBlur={() => setNameError(validateName(fullName))}
            error={nameError}
          />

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

          <TextInput
            ref={passwordRef}
            label="Password"
            requiredLabel
            type="password"
            autoComplete="new-password"
            helperText="Use at least 10 characters, including uppercase, lowercase, and a number."
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            onBlur={() => setPasswordError(validatePassword(password))}
            error={passwordError}
          />

          <TextInput
            ref={confirmRef}
            label="Confirm password"
            requiredLabel
            type="password"
            autoComplete="new-password"
            value={confirmPassword}
            onChange={(e) => setConfirmPassword(e.target.value)}
            onBlur={() => setConfirmError(validateConfirm(confirmPassword, password))}
            error={confirmError}
          />

          <Button type="submit" variant="primary" loading={submitting}>
            Create account
          </Button>
        </form>

        <p className="text-muted">
          Already have an account? <Link to="/login">Log in</Link>
        </p>
      </div>
    </main>
  );
}
