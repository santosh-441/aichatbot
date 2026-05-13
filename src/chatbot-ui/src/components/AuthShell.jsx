import { motion } from 'framer-motion';
import './AuthShell.css';

/**
 * Shared chrome for login and register screens.
 * Two-column editorial layout: technical side panel on the left,
 * the form on the right. Asymmetric, intentional.
 */
export default function AuthShell({ kicker, title, italic, subtitle, children, footer }) {
  return (
    <motion.div
      className="auth"
      initial={{ opacity: 0 }}
      animate={{ opacity: 1 }}
      exit={{ opacity: 0 }}
      transition={{ duration: 0.4 }}
    >
      {/* Left — editorial brand panel */}
      <aside className="auth__brand">
        <div className="auth__brand-top">
          <div className="auth__mark">
            <span className="marker marker--pulse" />
            <span className="label-mono label-mono--bright">SIGNAL — v0.2</span>
          </div>
          <div className="auth__meta">
            <span className="label-mono">SECURE TERMINAL</span>
          </div>
        </div>

        <div className="auth__brand-center">
          <div className="auth__quote">
            <span className="auth__quote-mark">“</span>
            <p>
              The model is <em>stateless</em>. The conversation
              <br />is what we choose to remember.
            </p>
          </div>
        </div>

        <div className="auth__brand-bottom">
          <div className="auth__readout">
            <Readout k="ENGINE" v="LLAMA 3.2 / OLLAMA" />
            <Readout k="TRANSPORT" v="HTTPS · JWT" />
            <Readout k="CONTEXT" v="CONVERSATIONAL" />
            <Readout k="STATE" v="ON" highlight />
          </div>
        </div>

        {/* Decorative numerals */}
        <div className="auth__numeral">∎</div>
      </aside>

      {/* Right — form */}
      <main className="auth__main">
        <div className="auth__form-wrap">
          <div className="auth__head">
            {kicker && <span className="label-mono label-mono--bright auth__kicker">{kicker}</span>}
            <h1 className="auth__title serif-display">
              {title}
              {italic && <em className="italic-display"> {italic}</em>}
            </h1>
            {subtitle && <p className="auth__subtitle">{subtitle}</p>}
          </div>

          {children}

          {footer && <div className="auth__footer">{footer}</div>}
        </div>

        <div className="auth__sig">
          <span className="label-mono">CHATBOT // SPRING BOOT 4 · POSTGRES · OLLAMA</span>
        </div>
      </main>
    </motion.div>
  );
}

function Readout({ k, v, highlight }) {
  return (
    <div className={`readout ${highlight ? 'readout--bright' : ''}`}>
      <span className="readout__k">{k}</span>
      <span className="readout__dots" />
      <span className="readout__v">{v}</span>
    </div>
  );
}
