import { useEffect, useRef, useState } from 'react';
import { motion, AnimatePresence } from 'framer-motion';
import { listDocuments, uploadDocument, deleteDocument } from '../lib/api';
import './DocumentsPanel.css';

export default function DocumentsPanel() {
  const [open, setOpen] = useState(false);
  const [docs, setDocs] = useState([]);
  const [uploading, setUploading] = useState(false);
  const [error, setError] = useState(null);
  const fileRef = useRef(null);

  async function refresh() {
    try {
      const list = await listDocuments();
      setDocs(list);
    } catch (err) {
      setError(err.message);
    }
  }

  useEffect(() => { refresh(); }, []);

  async function onFileSelected(e) {
    const file = e.target.files?.[0];
    e.target.value = '';   // reset so picking the same file again still fires
    if (!file) return;

    setError(null);
    setUploading(true);
    try {
      await uploadDocument(file);
      await refresh();
    } catch (err) {
      setError(err.message);
    } finally {
      setUploading(false);
    }
  }

  async function onDelete(id, e) {
    e.stopPropagation();
    if (!confirm('Delete this document and all its chunks?')) return;
    try {
      await deleteDocument(id);
      await refresh();
    } catch (err) {
      setError(err.message);
    }
  }

  return (
    <div className="docs">
      <button className="docs__toggle" onClick={() => setOpen(o => !o)}>
        <span className="label-mono label-mono--bright">// KNOWLEDGE BASE</span>
        <span className="docs__count">
          {docs.length > 0 && <span className="docs__count-num">{docs.length}</span>}
          <span className="docs__chevron">{open ? '−' : '+'}</span>
        </span>
      </button>

      <AnimatePresence initial={false}>
        {open && (
          <motion.div
            className="docs__body"
            initial={{ height: 0, opacity: 0 }}
            animate={{ height: 'auto', opacity: 1 }}
            exit={{ height: 0, opacity: 0 }}
            transition={{ duration: 0.25, ease: [0.16, 1, 0.3, 1] }}
          >
            <button
              className="btn docs__upload"
              onClick={() => fileRef.current?.click()}
              disabled={uploading}
            >
              {uploading ? 'INGESTING...' : 'UPLOAD FILE'}
            </button>
            <input
              ref={fileRef}
              type="file"
              hidden
              accept=".pdf,.txt,.md,application/pdf,text/plain,text/markdown"
              onChange={onFileSelected}
            />

            <p className="docs__hint label-mono">PDF · TXT · MD · 20MB MAX</p>

            {error && (
              <div className="docs__error label-mono">
                <span>ERR</span> {error}
              </div>
            )}

            {docs.length === 0 ? (
              <div className="docs__empty label-mono">No documents uploaded</div>
            ) : (
              <ul className="docs__list">
                {docs.map((d) => (
                  <li key={d.id} className="docs__item">
                    <div className="docs__item-main">
                      <span className="docs__item-name" title={d.filename}>{d.filename}</span>
                      <span className="docs__item-meta label-mono">
                        {d.chunkCount} CHUNKS · {formatSize(d.sizeBytes)}
                      </span>
                    </div>
                    <button
                      className="docs__item-del"
                      onClick={(e) => onDelete(d.id, e)}
                      title="Delete"
                    >
                      ×
                    </button>
                  </li>
                ))}
              </ul>
            )}
          </motion.div>
        )}
      </AnimatePresence>
    </div>
  );
}

function formatSize(bytes) {
  if (bytes == null) return '?';
  if (bytes < 1024) return bytes + ' B';
  if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(0) + ' KB';
  return (bytes / 1024 / 1024).toFixed(1) + ' MB';
}