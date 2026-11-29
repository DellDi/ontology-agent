'use client';

import { useState } from 'react';
import { initialObjectSelectionSchema, type InitialObjectSelection } from '@/infrastructure/java-backend/workspace-catalog';
import type { AnalysisObjectSelection } from '@/domain/analysis-execution/object-selection';
import type { JavaObjectReadResult } from '@/infrastructure/java-backend/object-read-contract';
import { javaObjectSelectionSchema } from '@/infrastructure/java-backend/object-read-contract';
import { objectRecordTitle } from '@/application/object-collection/presentation';
import { Button } from '@/components/ui/button';

type ReviewData = Pick<JavaObjectReadResult, 'datasetVersionSetId' | 'page' | 'objectType'>;
type ReviewProps = { data?: ReviewData } & (
  { executionId: string; onStart: (selection: AnalysisObjectSelection, label: string, question?: string) => void; onStartCatalog?: never }
  | { executionId?: never; onStart?: never; onStartCatalog: (selection: InitialObjectSelection, purpose: string, question?: string) => Promise<void> }
);

export function ScreenReviewPicker({ executionId, data, onStart, onStartCatalog }: ReviewProps) {
  const [pending, setPending] = useState(false);
  const [selected, setSelected] = useState<{ setId: string; rows: JavaObjectReadResult['page']['rows']; type: JavaObjectReadResult['objectType'] } | null>(null);
  const [purpose, setPurpose] = useState('');
  const [readOnly, setReadOnly] = useState(false);
  const [question, setQuestion] = useState('');
  const [error, setError] = useState('');
  const rows = selected?.rows ?? [];
  const changed = !!selected && !!data && selected.setId !== data.datasetVersionSetId;
  const canSubmit = !!data && rows.length > 0 && !changed && !!purpose.trim() && (!readOnly || !!question.trim()) && !pending;

  return <form className="space-y-4" aria-label={onStartCatalog ? '选择大屏分析' : '一起检查大屏'} onSubmit={async event => {
    event.preventDefault();
    if (!canSubmit) return;
    if (onStartCatalog) {
      setPending(true); setError('');
      try {
        await onStartCatalog(initialObjectSelectionSchema.parse({ datasetVersionSetId: selected!.setId, references: rows.map(row => row.reference) }),
          purpose.trim(), readOnly ? question.trim() : undefined);
      } catch (error) {
        setError(error instanceof Error ? error.message : '发起分析失败。');
      } finally { setPending(false); }
      return;
    }
    const selection = javaObjectSelectionSchema.parse({ executionId, datasetVersionSetId: selected!.setId,
      reference: rows[0].reference, ...(rows.length > 1 ? { additionalReferences: rows.slice(1).map(row => row.reference) } : {}) });
    onStart!(selection, `${rows.length} 张大屏的检查与改进`,
      `请检查所选大屏。用途：${purpose.trim()}\n逐屏结合主题、模块目的与指标检查内容安排，说明重点问题及依据，为支持的调整准备尚未应用的改造提案；明确无需修改、证据不足或超出能力的部分。`);
  }}>
    <p className="text-sm text-muted-foreground">选择最多三张大屏，说明这次要用它们完成什么工作。</p>
    <div className="space-y-1">
      {(data?.page.rows ?? []).map(row => <label key={row.reference.objectId} className="flex cursor-pointer items-start gap-3 rounded-md px-2 py-3 text-sm hover:bg-muted">
        <input type="checkbox" className="mt-1" checked={rows.some(item => item.reference.objectId === row.reference.objectId)} disabled={changed || pending} onChange={event => {
          if (!data) return;
          setError('');
          if (event.target.checked && rows.length === 3) { setError('每次最多检查三张大屏，请先取消一张。'); return; }
          const next = event.target.checked ? [...rows, row] : rows.filter(item => item.reference.objectId !== row.reference.objectId);
          setSelected(next.length ? { setId: data.datasetVersionSetId, rows: next, type: data.objectType } : null);
        }} />
        <span>{objectRecordTitle(row.properties, data?.objectType)}</span>
      </label>)}
    </div>
    {rows.length ? <p className="text-xs leading-5 text-muted-foreground">已选 {rows.length} 张：{rows.map(row => objectRecordTitle(row.properties, selected!.type)).join('、')} <button className="ml-2 py-1 text-primary hover:underline" type="button" disabled={pending} onClick={() => { setSelected(null); setError(''); }}>清空选择</button></p> : null}
    {changed ? <p role="alert" className="text-sm text-destructive">数据版本已更新，请清空选择后重新选择，避免混用两批数据。</p> : null}
    {onStartCatalog ? <fieldset className="flex flex-wrap gap-x-5 gap-y-2 text-sm" disabled={pending}>
      <legend className="mb-2 font-medium">分析方式</legend>
      <label className="flex items-center gap-2"><input type="radio" name="screen-analysis-mode" checked={!readOnly} onChange={() => setReadOnly(false)} />检查与改进</label>
      <label className="flex items-center gap-2"><input type="radio" name="screen-analysis-mode" checked={readOnly} onChange={() => setReadOnly(true)} />只读分析</label>
    </fieldset> : null}
    <label className="block space-y-2 text-sm">
      <span className="font-medium">这批大屏要用来做什么？</span>
      <textarea required disabled={pending} maxLength={180} value={purpose} onChange={event => setPurpose(event.target.value)} placeholder="例如：用于运营复盘，先看总览，再看变化和原因。请保留现有指标。" className="min-h-24 w-full rounded-md bg-muted/50 p-3 focus-visible:outline-2 focus-visible:outline-ring" />
    </label>
    {readOnly ? <label className="block space-y-2 text-sm">
      <span className="font-medium">想分析什么？</span>
      <textarea required disabled={pending} maxLength={100} value={question} onChange={event => setQuestion(event.target.value)} placeholder="例如：实际用图和当前场景推荐有哪些差异？" className="min-h-20 w-full rounded-md bg-muted/50 p-3 focus-visible:outline-2 focus-visible:outline-ring" />
    </label> : null}
    {error ? <p role="alert" className="text-sm text-destructive">{error}</p> : null}
    <div className="flex flex-wrap items-center gap-4">
      <Button type="submit" disabled={!canSubmit}>{pending ? '正在发起…' : readOnly ? '开始分析' : '检查并准备改法'}</Button>
      {!readOnly ? <p className="text-xs text-muted-foreground">先查看建议与预览，保存时逐项确认。</p> : null}
    </div>
  </form>;
}
