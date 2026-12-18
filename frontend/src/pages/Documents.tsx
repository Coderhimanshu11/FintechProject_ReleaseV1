import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useRef, useState, type FormEvent } from 'react'
import { api, ApiError, downloadFile } from '../api/client'
import type { DocumentResponse } from '../api/types'
import { Alert, Button, Card, EmptyState, Field, PageTitle, Select, Spinner, formatDateTime } from '../components/ui'

function formatSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`
}

export default function Documents() {
  const queryClient = useQueryClient()
  const documents = useQuery({ queryKey: ['documents'], queryFn: () => api<DocumentResponse[]>('/documents') })
  const fileRef = useRef<HTMLInputElement>(null)
  const [category, setCategory] = useState('IDENTITY_PROOF')
  const [message, setMessage] = useState<{ kind: 'success' | 'error'; text: string } | null>(null)

  const upload = useMutation({
    mutationFn: (formData: FormData) => api<DocumentResponse>('/documents', { method: 'POST', formData }),
    onSuccess: (d) => {
      setMessage({ kind: 'success', text: `${d.fileName} uploaded.` })
      if (fileRef.current) fileRef.current.value = ''
      queryClient.invalidateQueries({ queryKey: ['documents'] })
    },
    onError: (e) => setMessage({ kind: 'error', text: e instanceof ApiError ? e.message : 'Upload failed' }),
  })

  const remove = useMutation({
    mutationFn: (id: number) => api<void>(`/documents/${id}`, { method: 'DELETE' }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['documents'] }),
  })

  function onSubmit(e: FormEvent) {
    e.preventDefault()
    setMessage(null)
    const file = fileRef.current?.files?.[0]
    if (!file) {
      setMessage({ kind: 'error', text: 'Choose a file first.' })
      return
    }
    const formData = new FormData()
    formData.append('file', file)
    formData.append('category', category)
    upload.mutate(formData)
  }

  if (documents.isLoading) return <Spinner />

  return (
    <div>
      <PageTitle title="Documents" subtitle="Upload and manage your KYC and statement documents (max 5 MB)" />
      {message && <div className="mb-4"><Alert kind={message.kind}>{message.text}</Alert></div>}
      <div className="grid gap-4 lg:grid-cols-3">
        <Card className="lg:col-span-2">
          {documents.data && documents.data.length === 0 && <EmptyState message="No documents uploaded yet." />}
          <ul className="divide-y divide-black/5">
            {(documents.data ?? []).map((d) => (
              <li key={d.id} className="flex items-center justify-between gap-4 py-3">
                <div className="min-w-0">
                  <p className="truncate text-sm font-medium">{d.fileName}</p>
                  <p className="text-xs text-[#898781]">
                    {d.category ?? 'UNCATEGORIZED'} · {formatSize(d.sizeBytes)} · {formatDateTime(d.createdAt)}
                  </p>
                </div>
                <div className="flex shrink-0 gap-2">
                  <Button variant="secondary" onClick={() => downloadFile(`/documents/${d.id}/download`, d.fileName)}>
                    Download
                  </Button>
                  <Button variant="danger" onClick={() => remove.mutate(d.id)} disabled={remove.isPending}>
                    Delete
                  </Button>
                </div>
              </li>
            ))}
          </ul>
        </Card>
        <Card>
          <h2 className="mb-4 font-semibold">Upload document</h2>
          <form onSubmit={onSubmit} className="space-y-4">
            <Field label="Category">
              <Select value={category} onChange={(e) => setCategory(e.target.value)}>
                <option value="IDENTITY_PROOF">ID proof</option>
                <option value="ADDRESS_PROOF">Address proof</option>
                <option value="INCOME_PROOF">Income proof</option>
                <option value="STATEMENT">Statement</option>
                <option value="OTHER">Other</option>
              </Select>
            </Field>
            <Field label="File">
              <input ref={fileRef} type="file" required
                     className="w-full text-sm file:mr-3 file:rounded-lg file:border-0 file:bg-[#2a78d6] file:px-3 file:py-1.5 file:text-sm file:font-medium file:text-white hover:file:bg-[#256abf]" />
            </Field>
            <Button type="submit" disabled={upload.isPending}>
              {upload.isPending ? 'Uploading…' : 'Upload'}
            </Button>
          </form>
        </Card>
      </div>
    </div>
  )
}
