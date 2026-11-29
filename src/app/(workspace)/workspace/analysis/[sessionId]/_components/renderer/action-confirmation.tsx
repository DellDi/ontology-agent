'use client';

import { Button } from '@/components/ui/button';
import type { ActionState } from '@/infrastructure/java-backend/action-state';

export function ActionConfirmation({ status, enabled, busy, message, checkLabel, onConfirm }: {
  status: ActionState; enabled: boolean; busy: boolean; message: string; checkLabel: string; onConfirm: () => void;
}) {
  if (!enabled) return null;
  if (status === 'prepared') return <div className="space-y-2">
    <p className="text-sm">{message}</p>
    <Button type="button" disabled={busy} onClick={onConfirm}>{busy ? '正在保存…' : '确认并保存到 EasyV'}</Button>
  </div>;
  if (status === 'unknown' || status === 'context_pending' || status === 'applying') {
    return <Button type="button" variant="ghost" disabled={busy} onClick={onConfirm}>{busy ? '正在核查…' : checkLabel}</Button>;
  }
  return null;
}
