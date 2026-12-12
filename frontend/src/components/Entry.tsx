import { useState } from 'react'
import {
  Fingerprint,
  LockKeyhole,
  UploadCloud,
  FileSpreadsheet,
  LoaderCircle,
} from 'lucide-react'
import { Dialog, Brand } from './UI'
import { json, login, message } from '../lib/apiClient'
export function SignIn({ done }: { done: () => void }) {
  const [error, setError] = useState(''),
    [busy, setBusy] = useState(false)
  return (
    <Dialog title="GraphSCRIBE Sign-In" kind="signin">
      <div className="auth-art">
        <Brand />
        <div className="orb-field" id="auth-slot" />
      </div>
      <form
        onSubmit={async (e) => {
          e.preventDefault()
          const data = new FormData(e.currentTarget)
          setBusy(true)
          setError('')
          try {
            await login(
              String(data.get('username')),
              String(data.get('password')),
            )
            done()
          } catch (err) {
            setError(message(err))
          } finally {
            setBusy(false)
          }
        }}
      >
        <span className="modal-icon">
          <Fingerprint />
        </span>
        <h2>Welcome back</h2>
        <p>Sign in to your GraphSCRIBE workspace.</p>
        <label>
          Username
          <input
            name="username"
            autoComplete="username"
            required
            autoFocus
            placeholder="Enter your username"
          />
        </label>
        <label>
          Password
          <input
            name="password"
            type="password"
            autoComplete="current-password"
            required
            placeholder="Enter your password"
          />
        </label>
        {error && (
          <p className="error" role="alert">
            {error}
          </p>
        )}
        <button className="primary" disabled={busy}>
          <LockKeyhole />
          {busy ? 'Signing in…' : 'Sign in'}
        </button>
      </form>
    </Dialog>
  )
}
export function ImportCSV({
  close,
  done,
}: {
  close: () => void
  done: (s: string) => void
}) {
  const [file, setFile] = useState<File>(),
    [busy, setBusy] = useState(false),
    [err, setErr] = useState(''),
    [drag, setDrag] = useState(false)
  return (
    <Dialog title="Import email CSV" close={busy ? undefined : close}>
      <span className="modal-icon">
        <FileSpreadsheet />
      </span>
      <h2>Import email CSV</h2>
      <p>Choose a UTF-8 CSV with a subject or body column.</p>
      <label
        className={'drop ' + (drag ? 'over' : '')}
        onDragOver={(e) => {
          e.preventDefault()
          setDrag(true)
        }}
        onDragLeave={() => setDrag(false)}
        onDrop={(e) => {
          e.preventDefault()
          setDrag(false)
          if (!busy) setFile(e.dataTransfer.files[0])
        }}
      >
        <UploadCloud />
        <strong>{file?.name || 'Drop your CSV here'}</strong>
        <span>or browse files</span>
        <input
          type="file"
          aria-label="Choose CSV"
          accept=".csv,text/csv"
          disabled={busy}
          onChange={(e) => setFile(e.target.files?.[0])}
        />
      </label>
      {err && <p className="error">{err}</p>}
      <button
        className="primary"
        disabled={!file || busy}
        onClick={async () => {
          if (!file) return
          const body = new FormData()
          body.set('file', file)
          setBusy(true)
          try {
            const r = await json<{
              imported: number
              updated: number
              failed: number
            }>('/api/ingest/csv', { method: 'POST', body })
            done(
              r.imported +
                ' imported · ' +
                r.updated +
                ' updated · ' +
                r.failed +
                ' failed',
            )
          } catch (e) {
            setErr(message(e))
          } finally {
            setBusy(false)
          }
        }}
      >
        {busy ? <LoaderCircle className="spin" /> : <UploadCloud />}
        {busy ? 'Importing…' : 'Import emails'}
      </button>
    </Dialog>
  )
}
