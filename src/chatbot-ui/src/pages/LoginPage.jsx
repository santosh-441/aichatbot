import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import AuthShell from '../components/AuthShell.jsx';
import { login } from '../lib/api';

export default function LoginPage() {
  const navigate = useNavigate();
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState(null);
  const [loading, setLoading] = useState(false);

  async function handleSubmit(e) {
    e.preventDefault();
    setError(null);
    setLoading(true);
    try {
      await login(username.trim(), password);
      navigate('/chat', { replace: true });
    } catch (err) {
      setError(err.message || 'Authentication failed');
    } finally {
      setLoading(false);
    }
  }

  return (
    <AuthShell
      kicker="// AUTHENTICATE"
      title="Welcome"
      italic="back."
      subtitle="Resume your conversation. Your tokens are still on file."
      footer={
        <>No account?  <Link to="/register">Request access →</Link></>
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
            placeholder="bharath"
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
            autoComplete="current-password"
            placeholder="••••••••"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            required
          />
        </div>

        <button className="btn auth__submit" type="submit" disabled={loading}>
          {loading ? 'AUTHENTICATING...' : 'CONTINUE'}
          {!loading && <span className="auth__submit-arrow">→</span>}
        </button>
      </form>
    </AuthShell>
  );
}
