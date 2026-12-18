import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { api } from '../api/client'
import type { NotificationResponse } from '../api/types'
import { Badge, Button, Card, EmptyState, PageTitle, Spinner, formatDateTime } from '../components/ui'

export default function Notifications() {
  const queryClient = useQueryClient()
  const notifications = useQuery({
    queryKey: ['notifications'],
    queryFn: () => api<NotificationResponse[]>('/notifications'),
  })

  const markRead = useMutation({
    mutationFn: (id: number) => api<NotificationResponse>(`/notifications/${id}/read`, { method: 'POST' }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['notifications'] }),
  })

  if (notifications.isLoading) return <Spinner />

  return (
    <div>
      <PageTitle title="Notifications" subtitle="Event-driven alerts from your transactions (via Kafka)" />
      <Card>
        {notifications.data && notifications.data.length === 0 && (
          <EmptyState message="No notifications yet. They appear here after transactions when Kafka is running." />
        )}
        <ul className="divide-y divide-black/5">
          {(notifications.data ?? []).map((n) => (
            <li key={n.id} className="flex items-start justify-between gap-4 py-3">
              <div>
                <p className="flex items-center gap-2 text-sm font-medium">
                  {n.title}
                  {!n.read && <Badge tone="warn">New</Badge>}
                </p>
                <p className="mt-0.5 text-sm text-[#52514e]">{n.message}</p>
                <p className="mt-0.5 text-xs text-[#898781]">{formatDateTime(n.createdAt)}</p>
              </div>
              {!n.read && (
                <Button variant="secondary" onClick={() => markRead.mutate(n.id)} disabled={markRead.isPending}>
                  Mark read
                </Button>
              )}
            </li>
          ))}
        </ul>
      </Card>
    </div>
  )
}
