'use client';

import { useId, useRef, useState } from 'react';
import { nanoid } from 'nanoid';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { readLatestApplicationRename, requestApplicationRename, type ApplicationRename } from '@/infrastructure/java-backend/application-rename-client';
import { ActionConfirmation } from './action-confirmation';

export function ApplicationRenamePanel({ sessionId, executionId, datasetVersionSetId, appId }: {
  sessionId: string; executionId: string; datasetVersionSetId: string; appId: string;
}) {
  const nameId = useId();
  const [open, setOpen] = useState(false);
  const [name, setName] = useState('');
  const [view, setView] = useState<ApplicationRename>();
  const [error, setError] = useState<string>();
  const [busy, setBusy] = useState(false);
  const [loaded, setLoaded] = useState(false);
  const [confirmInterrupted, setConfirmInterrupted] = useState(false);
  const draft = useRef<{ name: string; requestId: string }>(null);
  const base = `/api/analysis/sessions/${encodeURIComponent(sessionId)}/application-renames`;
  const normalizedName = name.trim();

  async function loadLatest() {
    setLoaded(false);
    setBusy(true);
    setError(undefined);
    try {
      const query = new URLSearchParams({ executionId, datasetVersionSetId, appId });
      setView(await readLatestApplicationRename(`${base}/latest?${query}`, appId));
      setConfirmInterrupted(false);
      setLoaded(true);
    } catch (error) {
      setError(error instanceof Error ? error.message : '读取改名记录失败。');
    } finally {
      setBusy(false);
    }
  }

  function togglePanel() {
    setOpen(!open);
    if (!open) void loadLatest();
  }

  async function prepare() {
    if (busy || !normalizedName || [...normalizedName].length > 255) return;
    if (draft.current?.name !== normalizedName) draft.current = { name: normalizedName, requestId: nanoid() };
    setBusy(true);
    setError(undefined);
    try {
      setView(await requestApplicationRename(`${base}/prepare`, { appId, name: normalizedName }, {
        appId, executionId, datasetVersionSetId, ...draft.current,
      }));
    } catch (error) {
      setError(error instanceof Error ? error.message : '读取改名预览失败。');
    } finally {
      setBusy(false);
    }
  }

  async function confirm() {
    if (!view || busy) return;
    setBusy(true);
    setError(undefined);
    try {
      setView(await requestApplicationRename(`${base}/${encodeURIComponent(view.actionId)}/confirm`, {
        appId, name: view.afterName, actionId: view.actionId,
      }));
      setConfirmInterrupted(false);
    } catch (error) {
      setConfirmInterrupted(true);
      setError(error instanceof Error ? error.message : '保存结果待核查。');
    } finally {
      setBusy(false);
    }
  }

  function startOver() {
    draft.current = null;
    setView(undefined);
    setError(undefined);
    setConfirmInterrupted(false);
  }

  return <section className="space-y-3" aria-label="修改应用名称">
    <Button type="button" variant="outline" size="sm" aria-expanded={open} disabled={busy} onClick={togglePanel}>修改应用名称</Button>
    {open ? <>
      {!loaded ? busy ? <p role="status" className="text-sm text-muted-foreground">正在读取改名记录…</p>
        : <Button type="button" variant="ghost" size="sm" onClick={() => void loadLatest()}>重新读取改名记录</Button>
        : !view ? <form className="space-y-2" onSubmit={event => { event.preventDefault(); void prepare(); }}>
        <label htmlFor={nameId} className="text-sm font-medium">新应用名称</label>
        <Input id={nameId} value={name} maxLength={510} disabled={busy} onChange={event => { setName(event.target.value); setError(undefined); }} />
        <Button type="submit" size="sm" disabled={busy || !normalizedName || [...normalizedName].length > 255}>{busy ? '正在读取当前名称…' : '查看修改预览'}</Button>
      </form> : <div className="space-y-3">
        <dl className="grid grid-cols-[auto_minmax(0,1fr)] gap-x-3 gap-y-2 text-sm" aria-label="应用名称修改前后">
          <dt className="text-muted-foreground">原名称</dt><dd className="break-words">{view.beforeName || '未命名'}</dd>
          <dt className="text-muted-foreground">新名称</dt><dd className="break-words">{view.afterName}</dd>
        </dl>
        <ActionConfirmation status={confirmInterrupted ? 'unknown' : view.status} enabled busy={busy}
          message="确认保存应用名称？大屏页面标题、内容和布局保持原样。" checkLabel="核查同一次改名"
          onConfirm={() => void confirm()} />
        {view.status === 'verified' ? <p role="status" className="text-sm font-medium">应用名称已保存并核对</p> : null}
        {view.status === 'conflict' || view.status === 'failed' || view.status === 'verified' || (view.status === 'prepared' && !confirmInterrupted)
          ? <Button type="button" size="sm" variant="ghost" disabled={busy} onClick={startOver}>重新准备</Button> : null}
      </div>}
      {error || (loaded && view?.error) ? <p role="alert" className="text-sm text-destructive">{error ?? view?.error}</p> : null}
    </> : null}
  </section>;
}
