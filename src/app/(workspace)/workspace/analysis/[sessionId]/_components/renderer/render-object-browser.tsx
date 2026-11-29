'use client';

import { useEffect, useEffectEvent, useRef, useState, type ComponentType, type ReactNode } from 'react';
import { useQuery, useInfiniteQuery } from '@tanstack/react-query';
import { ChevronLeft, ChevronRight, Layers3, Loader2 } from 'lucide-react';
import { z } from 'zod';

import {
  EMPTY_CONTROLS, MAX_USER_FILTERS, reduceControls, requestScope,
  type CollectionControls, type ControlsAction,
} from '@/application/object-collection/collection-controls';
import { projectPrototypeLayout } from '@/application/prototype-layout/project-layout';
import { readAnalysisObjects } from '@/infrastructure/java-backend/object-read-client';
import { javaObjectReadRequestSchema, type JavaObjectReadRequest, type JavaObjectReadResult } from '@/infrastructure/java-backend/object-read-contract';
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs';
import { Button } from '@/components/ui/button';
import { cn } from '@/lib/utils';
import { formatShanghaiDateTime } from '@/lib/format-datetime';
import { objectRecordTitle, objectPropertyText, objectRecordSelectionLabel } from '@/application/object-collection/presentation';
import { ObjectCollectionControls } from './object-collection-controls';
import { SchemeAssessmentPanel } from './scheme-assessment-panel';
import { ScreenReviewPicker } from './screen-review-picker';
import { useActiveAnalysisWorkspace } from '../analysis-workspace-context';
import type { AnalysisObjectSelection } from '@/domain/analysis-execution/object-selection';
import { BlockImprovementPanel } from './block-improvement-panel';
import { ApplicationRenamePanel } from './application-rename-panel';
import { MetricDefinition } from './metric-definition';
import { PrototypeLayoutCanvas } from './prototype-layout-canvas';
import { chartPlaceholder, ComponentGlyph, PrototypeComponentPreview, type MetricPreviewStyle } from './prototype-component-preview';
import type { AnalysisInteractionUiRenderInput } from '../analysis-interaction-ui-renderer-registry';

type OpenSidePanel = AnalysisInteractionUiRenderInput['onOpenSidePanel'];
type SelectObject = AnalysisInteractionUiRenderInput['onObjectSelect'];
type Row = JavaObjectReadResult['page']['rows'][number];
type Type = JavaObjectReadResult['objectType'];
type Context = Pick<JavaObjectReadRequest, 'executionId' | 'datasetVersionSetId'> & { sessionId: string };

const browserPayload = z.object({
  datasetVersionSetId: javaObjectReadRequestSchema.shape.datasetVersionSetId,
  objectKey: javaObjectReadRequestSchema.shape.objectKey, filters: javaObjectReadRequestSchema.shape.filters,
  drilldownId: javaObjectReadRequestSchema.shape.drilldownId,
  scopeDescription: z.string().min(1), role: z.enum(['primary', 'supporting']).optional(),
}).strict();

function useObjectRead(context: Context, query: Omit<JavaObjectReadRequest, 'executionId' | 'datasetVersionSetId'>, enabled = true) {
  const body = { executionId: context.executionId, datasetVersionSetId: context.datasetVersionSetId, ...query };
  return useQuery({ queryKey: ['analysis-object', context.sessionId, body],
    queryFn: ({ signal }) => readAnalysisObjects(context.sessionId, body, signal), enabled,
    retry: false, staleTime: 0, gcTime: 0 });
}

function useRelated(context: Context, objectId: string, relation: string, objectKey: JavaObjectReadRequest['objectKey'] = 'easyv-prototype-layout') {
  return useInfiniteQuery({ queryKey: ['analysis-object-relation', context, objectKey, objectId, relation],
    initialPageParam: 0,
    queryFn: ({ signal, pageParam }) => readAnalysisObjects(context.sessionId, {
      executionId: context.executionId, datasetVersionSetId: context.datasetVersionSetId,
      objectKey, objectId, relation, limit: 200, offset: pageParam,
    }, signal),
    getNextPageParam: (page) => page.page.hasMore && page.page.offset + page.page.limit <= 10000
      ? page.page.offset + page.page.limit : undefined,
    enabled: !!objectId, retry: false, staleTime: 0, gcTime: 0,
  });
}

function Notice({ error }: { error: Error }) {
  return <p className="rounded-lg border border-destructive/25 bg-destructive/5 px-3 py-3 text-sm text-destructive" role="alert">{error.message}</p>;
}
function Pending({ children }: { children: string }) {
  return <p className="flex items-center gap-2 px-3 py-4 text-sm text-muted-foreground" role="status"><Loader2 className="size-4 motion-safe:animate-spin" aria-hidden />{children}</p>;
}
function label(row: Row, type?: Type) {
  if (type?.properties.some((property) => property.title && row.properties[property.key] != null && row.properties[property.key] !== '')) {
    return objectRecordTitle(row.properties, type);
  }
  if (row.reference.objectKey === 'easyv-prototype-component') return chartPlaceholder(row.properties.chartFamily).label;
  if (row.reference.objectKey === 'easyv-prototype-block') return regionLabel(row);
  if (row.reference.objectKey === 'easyv-prototype-layout') return '原型版式';
  return '记录';
}
type RowView = { title: (row: Row, type?: Type) => string; summary: (row: Row, type?: Type) => string };
const prototypeRows: RowView = { title: label,
  summary: (row) => row.reference.objectKey === 'easyv-prototype-component'
    ? chartPlaceholder(row.properties.chartFamily).label
    : [row.properties.blockCount == null ? null : `${row.properties.blockCount} 个区域`,
      row.properties.componentCount == null ? null : `${row.properties.componentCount} 个图表`].filter(Boolean).join(' · ') };
const metadataRows: RowView = { title: (row, type) => objectRecordTitle(row.properties, type), summary: (row, type) =>
  type?.properties.filter((property) => !property.identifier && !property.title && (property.prominent || property.type === 'TIME'))
    .filter((property) => row.properties[property.key] != null)
    .map((property) => objectPropertyText(property, row.properties[property.key])).join(' · ') ?? '' };

function regionLabel(row: Row) {
  const id = String(row.properties.blockId ?? row.reference.objectId).replace(/^page-\d+__/, '');
  return id.replace(/^(foot|footer|left|right|header)(?:_|$)/, (_, position: string) =>
    `${({ foot: '底部', footer: '底部', left: '左侧', right: '右侧', header: '顶部' } as Record<string, string>)[position]} `).replaceAll('_', ' · ');
}
function ObjectList({ title, rows, type, selected, onSelect, hasMore, loading, onMore }: {
  title: string; rows: Row[]; type?: Type; selected: Row | null; onSelect: (row: Row) => void;
  hasMore?: boolean; loading?: boolean; onMore?: () => void;
}) {
  return <section className="space-y-2">
    <h4 className="text-xs font-semibold text-muted-foreground">{title} · {rows.length}{hasMore ? '+' : ''}</h4>
    <div className="max-h-64 space-y-1 overflow-y-auto">
      {!rows.length ? <p className="px-3 py-3 text-xs text-muted-foreground">当前数据中没有关联对象。</p> : rows.map((row) => <button
        key={row.reference.objectId} type="button" aria-pressed={selected?.reference.objectId === row.reference.objectId && selected.reference.objectKey === row.reference.objectKey}
        onClick={() => onSelect(row)} className={cn('flex w-full flex-col items-start gap-1 rounded-md px-3 py-3 text-left text-xs hover:bg-muted focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-ring',
          selected?.reference.objectId === row.reference.objectId && selected.reference.objectKey === row.reference.objectKey && 'bg-accent text-accent-foreground')}>
        <span className="min-w-0 break-all font-medium">{viewOf(row.reference.objectKey).rows.title(row, type)}</span><span className="break-all text-muted-foreground">{viewOf(row.reference.objectKey).rows.summary(row, type)}</span>
      </button>)}
    </div>
    {hasMore && onMore ? <Button type="button" variant="ghost" size="sm" disabled={loading} onClick={onMore}>{loading ? '正在读取…' : '加载更多'}</Button> : null}
  </section>;
}

function ComponentComposition({ context, object, summary, onSelect }: {
  context: Context; object: Row; summary: NonNullable<JavaObjectReadResult['componentSummary']>; onSelect: (row: Row) => void;
}) {
  const [groupIndex, setGroupIndex] = useState<number | null>(null);
  const [offset, setOffset] = useState(0);
  const group = groupIndex === null ? null : summary.groups[groupIndex];
  const components = useObjectRead(context, { objectKey: object.reference.objectKey, objectId: object.reference.objectId,
    relation: 'components', filters: group ? [group.filter] : [], limit: 20, offset }, !!group);
  return <section className="space-y-3" aria-label="组件类型构成">
    <div className="flex items-baseline justify-between gap-2"><h4 className="text-xs font-semibold">组件类型构成</h4>
      <span className="text-xs text-muted-foreground">全部 {summary.total} 个组件</span></div>
    <p className="text-[10px] leading-4 text-muted-foreground">按所选{object.reference.objectKey === 'easyv-prototype-layout' ? '原型' : '区域'}的全部组件统计，点击数量查看对应组件。</p>
    {summary.groups.length ? <div className="grid grid-cols-2 gap-2">{summary.groups.map((item, index) => <button
      key={item.chartFamily ?? 'missing-family'} type="button" aria-pressed={index === groupIndex}
      aria-label={`查看${chartPlaceholder(item.chartFamily).label} ${item.count} 个组件`}
      onClick={() => { setGroupIndex(index); setOffset(0); }}
      className={cn('flex min-w-0 items-center gap-2 rounded-md px-3 py-3 text-left hover:bg-muted focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring', index === groupIndex && 'bg-accent text-accent-foreground')}>
      <ComponentGlyph family={item.chartFamily ?? ''} metricStyle="number" className="h-5 w-7 shrink-0 text-primary" />
      <span className="min-w-0 flex-1 break-words text-xs">{chartPlaceholder(item.chartFamily).label}</span>
      <span className="shrink-0 text-lg font-semibold tabular-nums">{item.count}</span>
    </button>)}</div> : <p className="py-3 text-xs text-muted-foreground">所选对象在本轮数据版本中没有组件。</p>}
    {group ? <div className="space-y-3 py-3">
      <p className="text-xs font-medium">{chartPlaceholder(group.chartFamily).label} · 共 {group.count} 个</p>
      {components.isPending ? <Pending>正在读取对应组件…</Pending> : null}
      {components.error ? <Notice error={components.error} /> : null}
      {components.data ? <>
        <ObjectList title="对应组件" rows={components.data.page.rows} type={components.data.objectType} selected={null} onSelect={onSelect} />
        <div className="flex items-center justify-between gap-2"><span className="text-[10px] text-muted-foreground">第 {Math.floor(offset / 20) + 1} 页</span>
          <div className="flex gap-1"><Button type="button" variant="ghost" size="sm" aria-label="上一页对应组件" disabled={offset === 0} onClick={() => setOffset(offset - 20)}><ChevronLeft className="size-4" /></Button>
            <Button type="button" variant="ghost" size="sm" aria-label="下一页对应组件" disabled={!components.data.page.hasMore || offset + 20 > 10000} onClick={() => setOffset(offset + 20)}><ChevronRight className="size-4" /></Button></div>
        </div>
      </> : null}
    </div> : null}
  </section>;
}

type DetailQuery = ReturnType<typeof useObjectRead>;
type ViewProps = { context: Context; root: Row; onObjectSelect?: SelectObject; onOpenSidePanel?: OpenSidePanel; rootType?: Type };

function PropertyContent({ property, value, presentation }: {
  property: Type['properties'][number]; value: Row['properties'][string];
  presentation?: NonNullable<JavaObjectReadResult['propertyPresentations']>[string];
}) {
  if (!presentation) return objectPropertyText(property, value);
  return <div className="space-y-3">
    <p className="text-xs leading-5 text-muted-foreground">{presentation.notice}</p>
    <dl className="space-y-3">{presentation.items.map((item, index) => <div key={index} className="space-y-1">
      <dt className="font-medium">{item.label}</dt><dd className="whitespace-pre-wrap break-words">{item.value}</dd>
    </div>)}</dl>
    <details className="text-xs"><summary className="cursor-pointer text-muted-foreground">查看完整源记录</summary>
      <p className="mt-2 whitespace-pre-wrap break-all leading-5">{String(value)}</p>
    </details>
  </div>;
}

function ObjectDetailPanel({ context, focus, detail, onFocus, onObjectSelect, hints, beforeProperties, afterProperties }: {
  context: Context; focus: Row; detail: DetailQuery; onFocus: (row: Row) => void; onObjectSelect?: SelectObject;
  hints?: { relation?: string; provenance?: string }; beforeProperties?: ReactNode; afterProperties?: ReactNode;
}) {
  const [relation, setRelation] = useState<Type['links'][number] | null>(null);
  const [metricsOpen, setMetricsOpen] = useState(false);
  const metrics = useObjectRead({ ...context, datasetVersionSetId: detail.data?.datasetVersionSetId ?? context.datasetVersionSetId },
    { objectKey: focus.reference.objectKey, objectId: focus.reference.objectId, includeRelatedMetrics: true }, metricsOpen && !!detail.data);
  const selected = detail.data?.page.rows[0] ?? focus;
  const type: Type | undefined = detail.data?.objectType;
  const title = viewOf(selected.reference.objectKey).rows.title(selected, type);
  const workspace = useActiveAnalysisWorkspace();
  const businessProperties = type?.properties.filter((property) => !property.identifier
    && selected.properties[property.key] != null && selected.properties[property.key] !== ''
    && !(workspace && (property.title || selected.properties[property.key] === title)));
  const primaryProperties = businessProperties?.filter((property) => property.prominent || !workspace && (property.title || property.type === 'TIME'));
  const otherProperties = businessProperties?.filter((property) => !primaryProperties?.includes(property));
  const propertyList = (properties: Type['properties'] | undefined) => <dl className="grid grid-cols-[minmax(5rem,auto)_minmax(0,1fr)] gap-x-4 gap-y-2 text-sm">
    {properties?.map((property) => {
      const presentation = detail.data?.propertyPresentations?.[property.key];
      return <div key={property.key} className={presentation ? 'col-span-2 space-y-3 py-3' : 'contents'}>
        <dt className={presentation ? 'font-semibold' : 'text-muted-foreground'}>{property.label}</dt>
        <dd className="whitespace-pre-wrap break-words leading-5"><PropertyContent property={property}
          value={selected.properties[property.key]} presentation={presentation} /></dd>
      </div>;
    })}
  </dl>;
  const traceProperties = type?.properties.filter((property) => property.identifier || Object.keys(property.valueLabels ?? {}).length);
  return <section className="space-y-4" aria-label="所选对象属性">
    {!workspace ? <h4 className="text-sm font-semibold">{type?.label ?? '对象属性'} · {title}</h4> : null}
    {onObjectSelect && !workspace ? <Button type="button" size="sm" variant="ghost" disabled={!detail.data?.page.rows[0] || !type}
      onClick={() => { if (detail.data?.page.rows[0] && type) onObjectSelect({ executionId: detail.data.executionId,
        datasetVersionSetId: detail.data.datasetVersionSetId, reference: selected.reference }, objectRecordSelectionLabel(selected.properties, type)); }}>
      针对这个对象追问
    </Button> : null}
    {detail.isPending ? <Pending>正在读取对象属性…</Pending> : null}
    {detail.error ? <Notice error={detail.error} /> : null}
    {detail.data?.renameAvailable && selected.reference.objectKey === 'easyv-ai-application'
      ? <ApplicationRenamePanel key={`${detail.data.executionId}:${detail.data.datasetVersionSetId}:${selected.reference.objectId}`}
        sessionId={context.sessionId} executionId={detail.data.executionId} datasetVersionSetId={detail.data.datasetVersionSetId}
        appId={selected.reference.objectId} /> : null}
    {beforeProperties}
    {type ? propertyList(primaryProperties) : null}
    {otherProperties?.length ? <details className="text-xs"><summary className="cursor-pointer text-muted-foreground">更多记录信息</summary>
      <div className="mt-3">{propertyList(otherProperties)}</div></details> : null}
    {afterProperties}
    {type?.links.some((link) => link.cardinality === 'ONE_TO_MANY') ? <div className="space-y-2">
      <Button type="button" variant="ghost" size="sm" aria-expanded={metricsOpen} onClick={() => setMetricsOpen(!metricsOpen)}>关联统计</Button>
      {metricsOpen ? <section aria-label="所选对象的关联统计" className="space-y-3 py-3">
        <p className="text-xs text-muted-foreground">按所选对象的全部关联记录统计，点击数量查看对应记录。</p>
        {metrics.isPending ? <Pending>正在统计关联记录…</Pending> : null}{metrics.error ? <Notice error={metrics.error} /> : null}
        {metrics.data && metrics.data.datasetVersionSetId !== detail.data?.datasetVersionSetId
          ? <p role="alert" className="text-xs text-destructive">数据已更新，请重新打开对象后查看统计。</p>
          : metrics.data?.relatedMetrics?.map((metric) => <div key={metric.relation} className="space-y-1">
            <Button type="button" size="sm" variant="ghost" onClick={() => {
              const link = type.links.find((candidate) => candidate.key === metric.relation); if (link) setRelation(link);
            }}>{metric.label}：{metric.count} ↗</Button>
            {metric.description ? <p className="text-xs leading-5 text-muted-foreground">{metric.description}</p> : null}
          </div>)}
      </section> : null}
    </div> : null}
    {type?.links.length ? <div className="flex flex-wrap gap-2">{type.links.map((link) => <Button key={link.key} type="button" variant="ghost" size="sm"
      aria-pressed={relation?.key === link.key} onClick={() => setRelation(link)}>查看{link.timeline?.title ?? link.targetLabel}</Button>)}</div> : null}
    {relation ? <RelatedObjectCollection key={`${relation.key}:${detail.data?.datasetVersionSetId ?? context.datasetVersionSetId}`}
      context={{ ...context, datasetVersionSetId: detail.data?.datasetVersionSetId ?? context.datasetVersionSetId }}
      source={selected} link={relation} selected={selected} onSelect={onFocus} /> : null}
    <details className="text-xs text-muted-foreground"><summary className="cursor-pointer">数据出处与版本</summary>
      <dl className="mt-3 grid grid-cols-[minmax(5rem,auto)_minmax(0,1fr)] gap-x-3 gap-y-2">
        {traceProperties?.map((property) => <div key={property.key} className="contents"><dt>{property.label}</dt>
          <dd className="break-all">{String(selected.properties[property.key] ?? '未提供')}</dd></div>)}
      </dl>
      {detail.data?.dataContext ? <div className="mt-2 space-y-1 leading-5">
        <p>集合捕获时间：{formatShanghaiDateTime(detail.data.dataContext.capturedAt)}（北京时间）</p>
        <p>有效权限范围：{detail.data.dataContext.scopeDescription}</p>
        <p>{hints?.provenance ?? '集合捕获时间表示本轮数据版本的捕获时间；源属性中的创建时间均不代表对象最后编辑时间。'}</p>
      </div> : null}
      <p className="mt-2 break-all leading-5">对象：{selected.reference.objectId}<br />产品版本：{selected.reference.productVersionId}<br />数据版本：{detail.data?.datasetVersionSetId ?? context.datasetVersionSetId}<br />来源执行：{context.executionId}</p>
    </details>
  </section>;
}

/** 复用对象关系读取；时间属性、名称与来源说明均来自本体声明。 */
export function RelatedObjectCollection({ context, source, link, selected, onSelect }: {
  context: Context; source: Row; link: Type['links'][number]; selected: Row | null; onSelect: (row: Row) => void;
}) {
  const [page, setPage] = useState<{ offset: number; version: string | null }>({ offset: 0, version: null });
  const related = useObjectRead({ ...context, datasetVersionSetId: page.version ?? context.datasetVersionSetId }, {
    objectKey: source.reference.objectKey, objectId: source.reference.objectId, relation: link.key, limit: 20,
    offset: page.offset, ...(link.timeline ? { order: [{ member: link.timeline.timeProperty, direction: 'DESC' as const }] } : {}),
  });
  const data = related.data;
  const changed = data && page.version !== null && data.datasetVersionSetId !== page.version;
  const move = (offset: number) => { if (data) setPage({ offset, version: data.datasetVersionSetId }); };
  return <section className="space-y-3" aria-label={link.timeline?.title ?? link.targetLabel}>
    {link.timeline ? <><h5 className="text-xs font-semibold">{link.timeline.title}</h5>
      <p className="text-xs leading-5 text-muted-foreground">{link.timeline.notice}</p></> : null}
    {related.isPending ? <Pending>正在读取关联记录…</Pending> : null}
    {related.error ? <Notice error={related.error} /> : null}
    {changed ? <p role="alert" className="text-xs text-destructive">数据已更新，请重新打开关联记录，避免混用不同版本。</p> : null}
    {data && !changed ? <>
      {link.timeline ? <ol className="max-h-80 space-y-3 overflow-y-auto">
        {!data.page.rows.length ? <li className="py-3 text-xs text-muted-foreground">当前数据中没有关联操作记录。</li> : data.page.rows.map((row) => <li key={row.reference.objectId}>
          <button type="button" onClick={() => onSelect(row)} aria-pressed={selected?.reference.objectId === row.reference.objectId && selected.reference.objectKey === row.reference.objectKey}
            className="w-full space-y-1 rounded-md px-3 py-3 text-left text-xs hover:bg-muted focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring">
            <p className="text-muted-foreground">{formatShanghaiDateTime(String(row.properties[link.timeline!.timeProperty] ?? ''))}（北京时间）</p>
            <p className="font-medium">{objectRecordTitle(row.properties, data.objectType)}</p>
            <p className="break-words text-muted-foreground">{data.objectType.properties.filter((property) => property.prominent && !property.identifier && !property.title && property.type !== 'TIME')
              .map((property) => objectPropertyText(property, row.properties[property.key])).join(' · ')}</p>
          </button>
        </li>)}
      </ol> : <ObjectList title={link.targetLabel} rows={data.page.rows} type={data.objectType} selected={selected} onSelect={onSelect} />}
      <div className="flex items-center justify-between gap-2">
        <span className="text-xs text-muted-foreground">第 {Math.floor(page.offset / 20) + 1} 页 · 本页 {data.page.rows.length} 条{data.page.hasMore ? '，还有更多' : ''}</span>
        <div className="flex gap-1"><Button type="button" variant="ghost" size="sm" aria-label="上一页关联记录" disabled={page.offset === 0} onClick={() => move(page.offset - 20)}><ChevronLeft className="size-4" /></Button>
          <Button type="button" variant="ghost" size="sm" aria-label="下一页关联记录" disabled={!data.page.hasMore || page.offset + 20 > 10000} onClick={() => move(page.offset + 20)}><ChevronRight className="size-4" /></Button></div>
      </div>
      {data.page.hasMore && page.offset + 20 > 10000 ? <p className="text-xs text-muted-foreground">已达到分页上限，请缩小查询范围后继续查看。</p> : null}
    </> : null}
  </section>;
}

function GenericObjectDetail({ context, root, onObjectSelect }: ViewProps) {
  const [focus, setFocus] = useState<Row>(root);
  const detail = useObjectRead(context, { objectKey: focus.reference.objectKey, objectId: focus.reference.objectId });
  return <div className="space-y-4">
    <ObjectDetailPanel key={`${focus.reference.objectKey}:${focus.reference.objectId}`} context={context} focus={focus} detail={detail}
      onFocus={setFocus} onObjectSelect={onObjectSelect} beforeProperties={detail.data?.objectType.links.filter((link) => link.prominent)
        .map((link) => <LinkedObjectPreview key={link.key} context={context} source={focus} link={link} />)} />
  </div>;
}

function LinkedObjectPreview({ context, source, link }: { context: Context; source: Row; link: Type['links'][number] }) {
  const related = useObjectRead(context, { objectKey: source.reference.objectKey, objectId: source.reference.objectId,
    relation: link.key, limit: 20 });
  const [selected, setSelected] = useState<Row | null>(null);
  const object = selected ?? related.data?.page.rows[0];
  const detail = useObjectRead(context, { objectKey: link.targetObjectKey, objectId: object?.reference.objectId }, !!object);
  const row = detail.data?.page.rows[0];
  return <section className="space-y-3 py-3" aria-label={link.targetLabel}>
    <h5 className="text-xs font-semibold">{link.targetLabel}</h5>
    {related.isPending || (object && detail.isPending) ? <Pending>正在读取关联信息…</Pending> : null}
    {related.error ? <Notice error={related.error} /> : null}{detail.error ? <Notice error={detail.error} /> : null}
    {related.data && !object ? <p className="text-xs text-muted-foreground">没有关联记录。</p> : null}
    {related.data && related.data.page.rows.length > 1 ? <ObjectList title={link.targetLabel} rows={related.data.page.rows}
      type={related.data.objectType} selected={object ?? null} onSelect={setSelected} /> : null}
    {related.data?.page.hasMore ? <p className="text-xs text-muted-foreground">这里只显示前 20 条，可通过下方关联入口继续查看。</p> : null}
    {row ? detail.data?.objectType.properties.filter((property) => property.prominent && !property.identifier).map((property) =>
      <div key={property.key} className="space-y-1"><p className="text-xs text-muted-foreground">{property.label}</p>
        <div className="whitespace-pre-wrap break-words text-sm leading-6"><PropertyContent property={property}
          value={row.properties[property.key]} presentation={detail.data?.propertyPresentations?.[property.key]} /></div></div>) : null}
  </section>;
}

function PrototypeDetail({ context, root, rootType, onObjectSelect, onOpenSidePanel }: ViewProps) {
  const workspace = useActiveAnalysisWorkspace();
  const initialized = useRef(false);
  const layoutId = typeof root.properties.appId === 'string' ? root.properties.appId : '';
  const layout = useObjectRead(context, { objectKey: 'easyv-prototype-layout', objectId: layoutId }, !!layoutId);
  const blocks = useRelated(context, layoutId, 'blocks');
  const components = useRelated(context, layoutId, 'components');
  const [focus, setFocus] = useState<Row>(root);
  const [metricStyle, setMetricStyle] = useState<MetricPreviewStyle>('number');
  const blockRows = blocks.data?.pages.flatMap((page) => page.page.rows) ?? [];
  const componentRows = components.data?.pages.flatMap((page) => page.page.rows) ?? [];
  const componentGeometry = components.data?.pages.some((page) => page.componentGeometry !== undefined)
    ? Object.assign({}, ...components.data.pages.map((page) => page.componentGeometry)) : undefined;
  const selected = workspace?.selection
    ? [root,...blockRows,...componentRows].find(row => row.reference.objectKey === workspace.selection!.reference.objectKey
      && row.reference.objectId === workspace.selection!.reference.objectId) ?? focus : workspace ? layout.data?.page.rows[0] ?? root : focus;
  const focusedBlock = selected.reference.objectKey === 'easyv-prototype-block' ? selected.reference.objectId
    : selected.reference.objectKey === 'easyv-prototype-component' ? selected.properties.blockKey : null;
  const selectedBlock = typeof focusedBlock === 'string' ? focusedBlock : undefined;
  const selectedRegion = blockRows.find((row) => row.reference.objectId === selectedBlock);
  const regionComponents = useRelated(context, selectedBlock ?? '', 'components', 'easyv-prototype-block');
  const regionComponentRows = regionComponents.data?.pages.flatMap((page) => page.page.rows) ?? [];
  const regionGeometry = regionComponents.data?.pages.some((page) => page.componentGeometry !== undefined)
    ? Object.assign({}, ...regionComponents.data.pages.map((page) => page.componentGeometry)) : undefined;
  const structure = layout.data?.structure;
  const pages = structure?.status === 'available' ? projectPrototypeLayout(structure.layout, blockRows) : [];

  function openFocus(row: Row, showPanel = true, updateSelection = true): void {
    const type = row.reference.objectKey === 'easyv-prototype-block' ? blocks.data?.pages[0]?.objectType
      : row.reference.objectKey === 'easyv-prototype-layout' ? layout.data?.objectType : regionComponents.data?.pages[0]?.objectType ?? components.data?.pages[0]?.objectType;
    const title = label(row,type ?? (rootType?.key === row.reference.objectKey ? rootType : undefined));
    if (workspace && updateSelection && onObjectSelect?.({executionId:context.executionId,datasetVersionSetId:layout.data?.datasetVersionSetId ?? context.datasetVersionSetId,reference:row.reference},title) === false) return;
    setFocus(row);
    if (showPanel) onOpenSidePanel?.({ title, testId: 'analysis-prototype-context',
      content: <PrototypeObjectContext context={context} focus={row} onFocus={openFocus} onObjectSelect={onObjectSelect} /> });
  }
  const initializeFocus = useEffectEvent(() => openFocus(root, window.matchMedia('(min-width: 1280px)').matches, false));
  useEffect(() => {
    if (!workspace || !layout.data || initialized.current) return;
    initialized.current = true;
    initializeFocus();
  },[workspace,root,layout.data]);

  if (!layoutId) return <p role="alert" className="text-sm text-destructive">对象缺少所属应用 ID，无法定位原型。</p>;
  return <div className="space-y-3">
    {!workspace ? <div className="space-y-2 py-1 text-sm">
      {layout.data?.sourceUrl ? <a href={layout.data.sourceUrl} target="_blank" rel="noopener noreferrer" className="font-medium text-primary underline underline-offset-4">在 EasyV 查看当前原型</a>
        : <p className="text-muted-foreground">尚未配置 EasyV 原型查看入口。</p>}
      <p className="text-xs leading-5 text-muted-foreground">下方用于观察结构。实际图形、配色及数据请在 EasyV 核对；原型中的示例数据不代表已接通业务数据。</p>
    </div> : null}
    <div className="flex flex-wrap items-center justify-between gap-2 py-2">
      {workspace && layout.data?.page.rows[0] ? <h2 className="text-[22px] font-semibold tracking-tight">{label(layout.data.page.rows[0],layout.data.objectType)}</h2> : <span className="text-sm font-medium">原型结构</span>}
      <Button type="button" variant="ghost" size="sm" onClick={() => { const row = layout.data?.page.rows[0]; if (row) openFocus(row); }} disabled={!layout.data}>版式属性</Button>
    </div>
    {layout.isPending || blocks.isPending ? <Pending>正在读取版式结构…</Pending> : null}
    {layout.error ? <Notice error={layout.error} /> : null}
    {blocks.error ? <Notice error={blocks.error} /> : null}
    {structure?.status === 'not_retained' ? <p className="rounded-lg bg-muted p-4 text-sm text-muted-foreground">本轮使用的历史版本未保留布局树。可以查看对象属性；重新采集并发布后，新分析才能展示结构图。</p> : null}
    {structure?.status === 'parse_failed' ? <p className="rounded-lg border border-destructive/25 p-4 text-sm text-destructive">源原型结构解析失败。请在版式属性中查看解析错误代码。</p> : null}
    {!blocks.isPending && !blocks.error ? <PrototypeLayoutCanvas pages={pages} blocks={blockRows} components={componentRows}
      componentGeometry={componentGeometry} pageSemantics={layout.data?.page.rows[0]?.properties.pageSemantics}
      selectedBlockId={selectedBlock} metricStyle={metricStyle} fitViewport={!!workspace} onSelect={openFocus}
      getLabel={row => label(row, blocks.data?.pages[0]?.objectType)} /> : null}
    {blocks.data?.pages.at(-1)?.page.hasMore ? <p className="text-xs text-muted-foreground">区域尚未读取完整，加载更多后补齐对象关联。</p> : null}
    {!workspace ? <p className="text-xs leading-5 text-muted-foreground">选择区域，查看它的组件结构。图形和数字均为示意，不代表实际业务数据。</p> : null}
    {blocks.data && !workspace ? <div className="@container">
    <div className="grid items-start gap-3 @min-[320px]:grid-cols-[minmax(0,1fr)_minmax(0,1.35fr)]">
      <section className="min-w-0 space-y-2" aria-label="原型区域列表">
        <h4 className="text-xs font-semibold text-muted-foreground">区域 · {blockRows.length}{blocks.hasNextPage ? '+' : ''}</h4>
        <div className="max-h-96 space-y-2 overflow-y-auto">
          {!blockRows.length ? <p className="px-3 py-3 text-xs text-muted-foreground">当前数据中没有关联区域。</p> : null}
          {blockRows.map((row) => <button key={row.reference.objectId} type="button" aria-label={`选择区域 ${label(row, blocks.data?.pages[0]?.objectType)}`} aria-pressed={row.reference.objectId === selectedBlock}
            title={label(row, blocks.data?.pages[0]?.objectType)} onClick={() => openFocus(row)} className={cn('flex w-full flex-col items-start gap-2 rounded-md px-2 py-3 text-left hover:bg-muted focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-ring', row.reference.objectId === selectedBlock && 'bg-accent text-accent-foreground')}>
            <PrototypeComponentPreview rows={componentRows.filter((component) => component.properties.blockKey === row.reference.objectId)} geometry={componentGeometry} metricStyle={metricStyle} thumbnail />
            <span className="min-w-0 space-y-1"><span className="block break-all text-xs font-medium">{label(row, blocks.data?.pages[0]?.objectType)}</span><span className="block whitespace-nowrap text-[10px] text-muted-foreground">{String(row.properties.componentCount ?? '—')} 个组件</span></span>
          </button>)}
        </div>
        {components.error ? <Notice error={components.error} /> : null}
        {components.hasNextPage ? <Button type="button" variant="ghost" size="sm" disabled={components.isFetchingNextPage} onClick={() => { void components.fetchNextPage(); }}>补齐结构缩略图</Button> : null}
        {blocks.hasNextPage ? <Button type="button" variant="ghost" size="sm" disabled={blocks.isFetchingNextPage} onClick={() => { void blocks.fetchNextPage(); }}>加载更多区域</Button> : null}
      </section>
      <section className="min-w-0 space-y-3" aria-label="所选区域组件">
        <div className="space-y-1"><h4 className="break-all text-xs font-semibold">{selectedRegion ? label(selectedRegion, blocks.data?.pages[0]?.objectType) : '选择区域查看指标'}</h4>
          <p className="text-[10px] text-muted-foreground">{!selectedBlock ? '点击上方原型或左侧区域，查看其中的指标和图形。' : regionComponents.isPending ? '组件结构' : `${regionComponentRows.length}${regionComponents.hasNextPage ? '+' : ''} 个组件 · ${regionGeometry === undefined ? '近似栅格布局' : '源比例布局'}`}</p></div>
        {selectedBlock && regionComponents.isPending ? <Pending>正在读取区域组件…</Pending> : null}
        {regionComponents.error ? <Notice error={regionComponents.error} /> : null}
        {regionComponents.data ? <>
          {regionComponentRows.some((row) => row.properties.chartFamily === 'single-value-metric') ? <div className="space-y-1.5">
            <div className="flex flex-wrap items-center gap-1" role="group" aria-label="单值指标示意样式">
              <span className="mr-1 text-[10px] text-muted-foreground">单值指标示意</span>
              {(['number', 'flip'] as const).map((style) => <Button key={style} type="button" size="sm" variant={metricStyle === style ? 'secondary' : 'ghost'} className="h-7 px-2 text-[10px]" aria-pressed={metricStyle === style} onClick={() => setMetricStyle(style)}>{style === 'number' ? '数字卡' : '翻牌器'}</Button>)}
            </div>
            <p className="text-[10px] leading-4 text-muted-foreground">源数据未区分这两种样式，可切换查看示意。</p>
          </div> : null}
          {regionComponentRows.length ? <PrototypeComponentPreview rows={regionComponentRows} geometry={regionGeometry} metricStyle={metricStyle} selected={selected.reference.objectId} onSelect={openFocus} getLabel={(row) => label(row, regionComponents.data?.pages[0]?.objectType)} />
            : <p className="py-4 text-xs text-muted-foreground">该区域没有关联组件。</p>}
          <div className="space-y-1.5">{regionComponentRows.map((row, index) => {
            const chartLabel = label(row, regionComponents.data?.pages[0]?.objectType);
            return <button key={row.reference.objectId} type="button" aria-label={`查看组件 ${chartLabel}`} aria-pressed={selected.reference.objectId === row.reference.objectId}
              onClick={() => openFocus(row)} className={cn('flex w-full items-center gap-2 rounded-md px-2 py-2 text-left text-xs hover:bg-muted focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring', selected.reference.objectId === row.reference.objectId && 'bg-accent text-accent-foreground')}>
              <ComponentGlyph family={String(row.properties.chartFamily ?? '')} metricStyle={metricStyle} className="h-5 w-8 shrink-0 text-primary" /><span className="min-w-0 flex-1 break-all">{chartLabel}</span><span className="text-[10px] text-muted-foreground">{index + 1}</span>
            </button>;
          })}</div>
          {regionComponents.hasNextPage ? <Button type="button" variant="ghost" size="sm" disabled={regionComponents.isFetchingNextPage} onClick={() => { void regionComponents.fetchNextPage(); }}>加载更多组件</Button> : null}
        </> : null}
      </section>
    </div>
    </div> : null}
    {!onOpenSidePanel ? <PrototypeObjectContext context={context} focus={focus} onFocus={setFocus} onObjectSelect={onObjectSelect} /> : null}
  </div>;
}


function CoreMetricEvidence({ context, blockId }: { context: Context; blockId: string }) {
  const components = useRelated(context, blockId, 'components', 'easyv-prototype-block');
  return <div className="space-y-4">
    <p className="text-xs font-medium text-primary">核心指标</p>
    {components.isPending ? <Pending>正在读取指标…</Pending> : null}
    {components.error ? <Notice error={components.error} /> : null}
    {components.data?.pages.flatMap(page => page.page.rows).map(row => <CoreMetricFields key={row.reference.objectId} context={context} row={row} />)}
    {components.data && !components.data.pages[0]?.page.rows.length ? <p className="text-sm text-muted-foreground">该核心区尚未配置指标。</p> : null}
    {components.hasNextPage ? <Button variant="ghost" size="sm" disabled={components.isFetchingNextPage} onClick={() => { void components.fetchNextPage(); }}>加载更多指标</Button> : null}
  </div>;
}

function CoreMetricFields({ context, row }: { context: Context; row: Row }) {
  const detail = useObjectRead(context, { objectKey: 'easyv-prototype-component', objectId: row.reference.objectId });
  const properties = detail.data?.page.rows[0]?.properties;
  return <div className="space-y-3 text-sm">
    {detail.isPending ? <Pending>正在读取指标口径…</Pending> : null}
    {detail.error ? <Notice error={detail.error} /> : null}
    {properties ? <MetricDefinition properties={properties} /> : null}
  </div>;
}

function PrototypeObjectContext({ context, focus, onFocus, onObjectSelect }: {
  context: Context; focus: Row; onFocus: (row: Row) => void; onObjectSelect?: SelectObject;
}) {
  const detail = useObjectRead(context, { objectKey: focus.reference.objectKey, objectId: focus.reference.objectId,
    includeComponentSummary: focus.reference.objectKey === 'easyv-prototype-block'
      || focus.reference.objectKey === 'easyv-prototype-layout' && focus.properties.parseStatus === 'ok' ? true : undefined });
  const selected = detail.data?.page.rows[0] ?? focus;
  const workspace = useActiveAnalysisWorkspace();
  const targetId = focus.reference.objectKey === 'easyv-prototype-component' ? focus.properties.blockKey : focus.reference.objectId;
  const related = workspace?.proposals.filter(item => item.view?.selection.reference.objectKey === 'easyv-prototype-block'
    && item.view.selection.reference.objectId === targetId) ?? [];
  const evidence = <ObjectDetailPanel key={`${focus.reference.objectKey}:${focus.reference.objectId}`} context={context} focus={focus} detail={detail}
      onFocus={onFocus} onObjectSelect={onObjectSelect}
      hints={{ relation: '显示前 20 个关联对象。完整区域和组件可在上方列表中继续加载。',
        provenance: '组件构成只统计所选原型或区域。集合捕获时间表示本轮数据版本的捕获时间；原型创建时间是源属性，均不代表组件最后编辑时间。' }}
      beforeProperties={selected.reference.objectKey === 'easyv-prototype-block' && selected.properties.metricRole === 'core'
        ? <CoreMetricEvidence context={context} blockId={selected.reference.objectId} /> : null}
      afterProperties={<>
        {selected.reference.objectKey === 'easyv-prototype-layout' && selected.properties.parseStatus !== 'ok'
          ? <p className="text-xs text-muted-foreground">结构解析未完成，错误详情见记录信息。</p> : null}
        {detail.data?.componentSummary ? <details className="text-sm"><summary className="cursor-pointer text-muted-foreground">组件构成</summary>
          <div className="mt-3"><ComponentComposition key={`${context.executionId}:${context.datasetVersionSetId}:${selected.reference.objectKey}:${selected.reference.objectId}`}
            context={context} object={selected} summary={detail.data.componentSummary} onSelect={onFocus} /></div>
        </details> : null}
        {selected.reference.objectKey === 'easyv-prototype-block' && selected.properties.metricRole !== 'core' && detail.data?.page.rows[0] ? <SchemeAssessmentPanel key={`${selected.reference.objectId}:${selected.reference.productVersionId}`} sessionId={context.sessionId}
          selection={{ executionId: context.executionId, datasetVersionSetId: detail.data.datasetVersionSetId, reference: selected.reference }} /> : null}
      </>} />;
  if (!workspace) return evidence;
  return <Tabs key={`${focus.reference.objectId}:${related.length > 0}`} defaultValue={related.length ? "suggestions" : "evidence"} className="space-y-4">
    <TabsList className="w-full justify-start bg-transparent">
      <TabsTrigger value="suggestions">修改建议{related.length ? ` · ${related.length}` : ''}</TabsTrigger>
      <TabsTrigger value="evidence">指标详情</TabsTrigger>
    </TabsList>
    <TabsContent value="suggestions" className="space-y-5">
      {related.map(item => <BlockImprovementPanel key={`${item.reference.executionId}:${item.reference.invocationId}`} {...item.reference} expanded />)}
      {!related.length ? <div className="space-y-4 py-3">
        <p className="text-sm leading-6 text-muted-foreground">{workspace.proposals.some(item=>!item.view&&!item.error)
          ? '正在读取建议…' : '暂无修改建议。'}</p>
        {workspace.proposals.some(item=>item.error) ? <p role="alert" className="text-sm text-destructive">部分提案读取失败，可在顶部“改进建议”中查看原因。</p> : null}
        {onObjectSelect && detail.data?.page.rows[0] ? <Button type="button" onClick={()=>onObjectSelect({executionId:detail.data!.executionId,datasetVersionSetId:detail.data!.datasetVersionSetId,reference:selected.reference},label(selected,detail.data?.objectType),'请检查当前选中对象，说明有依据的问题与改进建议；保留业务目标与指标，证据不足请明确说明。')}>分析当前对象</Button> : null}
      </div> : null}
    </TabsContent>
    <TabsContent value="evidence">{evidence}</TabsContent>
  </Tabs>;

}

type ObjectView = { rows: RowView; Detail: ComponentType<ViewProps> };
const prototypeView: ObjectView = { rows: prototypeRows, Detail: PrototypeDetail };
const metadataView: ObjectView = { rows: metadataRows, Detail: GenericObjectDetail };
const objectViews: Partial<Record<Row['reference']['objectKey'], ObjectView>> = {
  'easyv-prototype-layout': prototypeView, 'easyv-prototype-block': prototypeView, 'easyv-prototype-component': prototypeView,
};
function viewOf(objectKey: Row['reference']['objectKey']) { return objectViews[objectKey] ?? metadataView; }

function ObjectBrowser({ context, objectKey, filters, drilldownId, scopeDescription, onObjectSelect, onOpenSidePanel, focusedObject }: {
  context: Context; objectKey: JavaObjectReadRequest['objectKey']; filters: JavaObjectReadRequest['filters']; drilldownId?: string | null; scopeDescription: string; focusedObject?: AnalysisObjectSelection; onObjectSelect?: SelectObject; onOpenSidePanel?: OpenSidePanel;
}) {
  const workspace = useActiveAnalysisWorkspace();
  const [offset, setOffset] = useState(0);
  const [reviewing, setReviewing] = useState(false);
  const [selected, setSelected] = useState<Row | null>(null);
  const [controls, setControls] = useState<CollectionControls>(EMPTY_CONTROLS);
  const [knownType, setKnownType] = useState<Type | null>(null);
  const maxFilters = drilldownId ? MAX_USER_FILTERS : Math.min(MAX_USER_FILTERS, 10 - (filters?.length ?? 0));
  // 排序或筛选变化会改变集合：回到第一页并清除旧选中；无变化的操作不触发。
  const change = (action: ControlsAction) => {
    const next = reduceControls(controls, action, maxFilters);
    if (next === controls) return;
    setControls(next); setOffset(0); setSelected(null); onOpenSidePanel?.(null);
  };
  const list = useObjectRead(context, focusedObject
    ? {objectKey:focusedObject.reference.objectKey,objectId:focusedObject.reference.objectId,limit:1}
    : { objectKey, drilldownId, limit: 20, offset, ...requestScope({ filters, drilldownId }, controls) });
  // 读取失败时仍保留上次的字段声明，用户才能移除导致失败的条件。
  if (list.data && list.data.objectType !== knownType) setKnownType(list.data.objectType);
  const root = selected ?? (list.data?.page.rows.length === 1 && !list.data.page.hasMore ? list.data.page.rows[0] : undefined);
  const Detail = root ? viewOf(root.reference.objectKey).Detail : null;
  const singleTarget = !!focusedObject || !offset && list.data?.page.rows.length === 1 && !list.data.page.hasMore
    && !controls.order && !controls.filters.length && (workspace || filters?.some(filter => filter.operator === 'EQUALS'
      && filter.values.length === 1 && knownType?.properties.some(property => property.key === filter.member && property.identifier)));
  return <div className="space-y-5" data-testid="analysis-object-browser">
    {!singleTarget && objectKey === 'easyv-prototype-layout' && onObjectSelect ? <Button type="button" variant="ghost" onClick={() => { setReviewing(value => !value); setSelected(null); onOpenSidePanel?.(null); }}>{reviewing ? '返回浏览大屏' : '选择大屏一起检查与改进'}</Button> : null}
    {drilldownId ? <p className="text-xs leading-5 text-muted-foreground">{scopeDescription}</p> : null}
    {!workspace ? <p className="text-xs leading-5 text-muted-foreground">当前对象按最新已发布数据读取；历史回答保留当时结论，数量与属性可能已变化。</p> : null}
    {!singleTarget && list.data?.page.hasMore ? <p className="text-xs leading-5 text-muted-foreground">这里只显示当前页，可翻页继续查看。</p> : null}
    {!singleTarget ? <details open={!root || !!list.error} className="py-2">
      <summary className="cursor-pointer text-sm font-medium">{selected ? `切换${list.data?.objectType.label ?? '查看对象'}` : '选择要查看的内容'}</summary>
      <div className="mt-3 space-y-4">
    {knownType && !singleTarget ? <ObjectCollectionControls key={`${context.executionId}:${objectKey}:${drilldownId ?? 'scope'}`} properties={knownType.properties.filter((property) => !property.identifier)}
      controls={controls} maxFilters={maxFilters} onChange={change} /> : null}
    {list.isPending ? <Pending>正在读取当前对象…</Pending> : null}
    {list.error ? <Notice error={list.error} /> : null}
    {list.data && !singleTarget ? <>
      {!list.data.page.rows.length ? <div className="py-8 text-center"><Layers3 className="mx-auto mb-3 size-6 text-muted-foreground" aria-hidden /><p className="text-sm font-medium">{controls.order || controls.filters.length ? '没有符合当前筛选的对象' : '当前范围没有可查看的对象'}</p><p className="mt-1 text-xs text-muted-foreground">{controls.filters.length ? '可以调整或清除上方筛选条件。' : '可以调整分析条件后重新发起分析。'}</p></div> : !reviewing ? <ObjectList title={list.data.objectType.label} rows={list.data.page.rows} type={list.data.objectType} selected={root ?? null} onSelect={(row) => { setSelected(row); onOpenSidePanel?.(null); }} /> : null}
      {offset > 0 || list.data.page.hasMore ? <div className="flex items-center justify-between gap-2"><span className="text-xs text-muted-foreground">第 {Math.floor(offset / 20) + 1} 页</span><div className="flex gap-1">
        <Button type="button" size="sm" variant="ghost" aria-label="上一页对象" disabled={!offset || list.isFetching} onClick={() => { setOffset(offset - 20); setSelected(null); onOpenSidePanel?.(null); }}><ChevronLeft className="size-4" /></Button>
        <Button type="button" size="sm" variant="ghost" aria-label="下一页对象" disabled={!list.data.page.hasMore || offset >= 10000 || list.isFetching} onClick={() => { setOffset(offset + 20); setSelected(null); onOpenSidePanel?.(null); }}><ChevronRight className="size-4" /></Button>
      </div></div> : null}
    </> : null}
      </div>
    </details> : null}
    {reviewing && onObjectSelect ? <ScreenReviewPicker executionId={context.executionId} data={list.data} onStart={onObjectSelect} /> : null}
    {!reviewing && root && Detail ? <Detail key={`${root.reference.objectKey}:${root.reference.objectId}`} context={context} root={root} rootType={list.data?.objectType} onObjectSelect={onObjectSelect} onOpenSidePanel={onOpenSidePanel} /> : null}
  </div>;
}

export function renderObjectBrowserBlock({ renderedBlock, onObjectSelect, onOpenSidePanel, focusedObject }: AnalysisInteractionUiRenderInput) {
  const payload = browserPayload.safeParse(renderedBlock.payload);
  const { sessionId, executionId } = renderedBlock.source;
  if (!payload.success || !sessionId || !executionId) return <p role="alert" className="text-sm text-destructive">原型查看入口缺少有效的执行上下文，无法读取对象。</p>;
  return <ObjectBrowser key={`${executionId}:${payload.data.drilldownId ?? 'query-scope'}`} context={{ sessionId, executionId, datasetVersionSetId: payload.data.datasetVersionSetId }}
    objectKey={payload.data.objectKey} filters={payload.data.filters} drilldownId={payload.data.drilldownId} scopeDescription={payload.data.scopeDescription} onObjectSelect={onObjectSelect} onOpenSidePanel={onOpenSidePanel} focusedObject={focusedObject} />;
}
