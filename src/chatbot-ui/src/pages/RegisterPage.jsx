import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import AuthShell from '../components/AuthShell.jsx';
import { register } from '../lib/api';

export default function RegisterPage() {
  const navigate = useNavigate();
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [confirm, setConfirm] = useState('');
  const [error, setError] = useState(null);
  const [loading, setLoading] = useState(false);

  function validate() {
    if (username.trim().length < 3) return 'Username must be at least 3 characters.';
    if (username.trim().length > 50) return 'Username must be 50 characters or fewer.';
    if (password.length < 8) return 'Password must be at least 8 characters.';
    if (password !== confirm) return 'Passwords do not match.';
    return null;
  }

  async function handleSubmit(e) {
    e.preventDefault();
    const v = validate();
    if (v) { setError(v); return; }
    setError(null);
    setLoading(true);
    try {
      await register(username.trim(), password);
      navigate('/chat', { replace: true });
    } catch (err) {
      setError(err.message || 'Could not create account');
    } finally {
      setLoading(false);
    }
  }

  return (
    <AuthShell
      kicker="// CREATE ACCESS"
      title="Open a"
      italic="signal."
      subtitle="One identity. One conversation history. Stored on your terms."
      footer={
        <>Already have an account?  <Link to="/login">Sign in →</Link></>
      }
    >
      <form className="auth__form" onSubmit={handleSubmit}>
        {error && (
          <div className="auth__error" role="alert">
            <span className="auth__error-tag">ERR</span>
            <span>{error}</span>
          </div>
        )}

        <div className="field">
          <label className="field__label" htmlFor="username">Username</label>
          <input
            id="username"
            className="field__input"
            type="text"
            autoComplete="username"
            placeholder="3 — 50 chars"
            value={username}
            onChange={(e) => setUsername(e.target.value)}
            required
          />
        </div>

        <div className="field">
          <label className="field__label" htmlFor="password">Password</label>
          <input
            id="password"
            className="field__input"
            type="password"
            autoComplete="new-password"
            placeholder="min 8 characters"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            required
          />
        </div>

        <div className="field">
          <label className="field__label" htmlFor="confirm">Confirm</label>
          <input
            id="confirm"
            className="field__input"
            type="password"
            autoComplete="new-password"
            placeholder="repeat password"
            value={confirm}
            onChange={(e) => setConfirm(e.target.value)}
            required
          />
        </div>

        <button className="btn auth__submit" type="submit" disabled={loading}>
          {loading ? 'PROVISIONING...' : 'OPEN ACCOUNT'}
          {!loading && <span className="auth__submit-arrow">→</span>}
        </button>
      </form>
    </AuthShell>
  );
}
