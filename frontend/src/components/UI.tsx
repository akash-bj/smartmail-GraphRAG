import { useEffect, useRef, type ReactNode } from 'react'
import { X } from 'lucide-react'

export function Mark() {
  return (
    <svg
      width="32"
      height="35"
      viewBox="0 0 36 38"
      fill="none"
      aria-hidden="true"
    >
      <path
        fill="#102832"
        d="M18 2 33 10.5v16L18 36 3 27V11Z"
        stroke="#37d9e9"
        strokeWidth="2"
      />
      <path
        d="m18 2 1 12 14-3.5M3 11l16 3-8 9 7 13m-7-13 22 3.5M19 14l5 8-6 14"
        stroke="#3ed4e4"
        strokeWidth="1.5"
      />
      <path d="m18 6-5 9 4 9 6-10Z" fill="#6cedef" />
      <path d="m18 6-1 18 6-10Z" fill="#239aac" />
      <circle cx="19" cy="14" r="3" fill="#adfaff" />
    </svg>
  )
}
export function Brand() {
  return (
    <div className="brand">
      <Mark />
      <span>
        Graph<strong>SCRIBE</strong>
      </span>
    </div>
  )
}
export function Dialog({
  title,
  close,
  children,
  kind = '',
}: {
  title: string
  close?: () => void
  children: ReactNode
  kind?: string
}) {
  const ref = useRef<HTMLDialogElement>(null)
  useEffect(() => {
    const d = ref.current
    d?.showModal()
    return () => d?.close()
  }, [])
  return (
    <dialog
      ref={ref}
      aria-label={title}
      className={'glass-dialog ' + kind}
      onCancel={(e) => {
        e.preventDefault()
        close?.()
      }}
      onClick={(e) => {
        if (e.target === ref.current && close) {
          const r = ref.current.getBoundingClientRect()
          if (
            e.clientX < r.left ||
            e.clientX > r.right ||
            e.clientY < r.top ||
            e.clientY > r.bottom
          )
            close()
        }
      }}
    >
      {close && (
        <button className="close icon" aria-label="Close" onClick={close}>
          <X size={18} />
        </button>
      )}
      {children}
    </dialog>
  )
}
