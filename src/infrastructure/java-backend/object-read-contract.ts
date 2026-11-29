import { z } from 'zod';
import { readableObjectKeys } from '@/domain/analysis-execution/object-selection';
import type { PrototypeLayoutNode, PrototypeComponentGeometry } from '@/domain/prototype-layout/models';

const objectKey = z.enum(readableObjectKeys);
const summaryObjectKeys: readonly string[] = ['easyv-prototype-layout', 'easyv-prototype-block'];
const scalar = z.union([z.string(), z.number(), z.boolean(), z.null()]);

const selectionReferenceSchema = z.object({ objectKey, objectId: z.string().min(1).max(500), productVersionId: z.string().min(1).max(500) }).strict();

export const javaObjectSelectionSchema = z.object({
  executionId: z.string().min(1).max(500), datasetVersionSetId: z.string().min(1).max(500),
  reference: selectionReferenceSchema,
  additionalReferences: z.array(selectionReferenceSchema).min(1).max(2).optional(),
}).strict().superRefine((selection, context) => {
  if (!selection.additionalReferences) return;
  const references = [selection.reference, ...selection.additionalReferences];
  if (references.some(reference => reference.objectKey !== 'easyv-prototype-layout' || reference.productVersionId !== selection.reference.productVersionId)
      || new Set(references.map(reference => reference.objectId)).size !== references.length) {
    context.addIssue({ code: 'custom', message: '一起检查只能选择同一数据版本下不同的大屏原型。' });
  }
});

export const javaObjectReadRequestSchema = z.object({
  executionId: z.string().min(1),
  datasetVersionSetId: z.string().min(1),
  objectKey,
  includeComponentSummary: z.boolean().nullable().optional(),
  includeRelatedMetrics: z.boolean().nullable().optional(),
  drilldownId: z.string().min(1).max(500).nullable().optional(),
  objectId: z.string().min(1).max(500).nullable().optional(),
  relation: z.string().min(1).nullable().optional(),
  filters: z.array(z.object({
    member: z.string().min(1),
    operator: z.enum(['EQUALS', 'NOT_EQUALS', 'CONTAINS', 'GT', 'GTE', 'LT', 'LTE', 'SET', 'NOT_SET']),
    values: z.array(z.string().min(1).max(500)).max(100),
  }).strict()).max(10).nullable().optional(),
  order: z.array(z.object({
    member: z.string().min(1), direction: z.enum(['ASC', 'DESC']),
  }).strict()).max(4).nullable().optional(),
  limit: z.number().int().min(1).max(200).nullable().optional(),
  offset: z.number().int().min(0).max(10000).nullable().optional(),
}).strict().superRefine((request, context) => {
  if (request.includeRelatedMetrics && (!request.objectId || request.relation || request.drilldownId)) {
    context.addIssue({ code: 'custom', message: '关联统计只能读取单个对象详情。' });
  }
  if (request.includeComponentSummary && (!request.objectId || request.relation || request.drilldownId
      || !summaryObjectKeys.includes(request.objectKey))) {
    context.addIssue({ code: 'custom', message: '组件构成统计仅支持原型版式或区域详情。' });
  }
});

export const javaResultDrilldownSchema = z.object({
  id: z.string().min(1).max(500), row: z.number().int().min(0), column: z.number().int().min(0),
  objectKey, scopeDescription: z.string().min(1),
  filters: javaObjectReadRequestSchema.shape.filters.unwrap().unwrap(),
}).strict();

// 树由 Java 解析器生成，展示端不解析 XML，也不补造缺失几何。
export type JavaLayoutNode = PrototypeLayoutNode;
export const javaLayoutNodeSchema: z.ZodType<JavaLayoutNode> = z.lazy(() => z.object({
  tag: z.string().min(1),
  attributes: z.record(z.string(), z.string()),
  children: z.array(javaLayoutNodeSchema),
}).strict());

export const javaComponentGeometrySchema: z.ZodType<PrototypeComponentGeometry> = z.union([
  z.object({ status: z.literal('available'), errorCode: z.null(), box: z.object({
    x: z.number().min(0).max(100), y: z.number().min(0).max(100),
    width: z.number().positive().max(100), height: z.number().positive().max(100),
  }).strict().refine((box) => box.x + box.width <= 100 && box.y + box.height <= 100, '组件外框超出区域。') }).strict(),
  z.object({ status: z.enum(['missing', 'invalid']), errorCode: z.string().min(1), box: z.null() }).strict(),
]);

const objectReadResultSchema = z.object({
  datasetVersionSetId: z.string().min(1),
  ontologyVersionId: z.string().min(1),
  propertyPresentations: z.record(z.string().min(1), z.object({
    items: z.array(z.object({ label: z.string().min(1), value: z.string().min(1) }).strict()),
    notice: z.string().min(1),
  }).strict()).nullable().optional(),
  sourceUrl: z.url().refine((url) => /^https?:\/\//.test(url)).nullable().optional(),
  renameAvailable: z.boolean().optional(),
  componentGeometry: z.record(z.string(), javaComponentGeometrySchema).optional(),
  componentSummary: z.object({
    total: z.number().int().min(0),
    groups: z.array(z.object({
      chartFamily: z.string().min(1).max(500).nullable(), count: z.number().int().positive(),
      filter: z.object({ member: z.literal('chartFamily'), operator: z.enum(['EQUALS', 'NOT_SET']),
        values: z.array(z.string().min(1).max(500)).max(1) }).strict(),
    }).strict()).max(5000),
  }).strict().nullable().optional(),
  relatedMetrics: z.array(z.object({ relation: z.string().min(1), label: z.string().min(1),
    description: z.string().nullable(), count: z.number().int().min(0),
  }).strict()).nullable().optional(),
  dataContext: z.object({ capturedAt: z.iso.datetime({ offset: true }), scopeDescription: z.string().min(1) }).strict().nullable().optional(),
  objectType: z.object({
    key: objectKey, label: z.string().min(1),
    properties: z.array(z.object({ key: z.string().min(1), label: z.string().min(1),
      type: z.enum(['STRING', 'NUMBER', 'BOOLEAN', 'TIME']), identifier: z.boolean().optional(),
      title: z.boolean().optional(), prominent: z.boolean().optional(), valueLabels: z.record(z.string(), z.string()).optional() }).strict()),
    links: z.array(z.object({ key: z.string().min(1), targetObjectKey: objectKey,
      targetLabel: z.string().min(1), prominent: z.boolean().optional(),
      cardinality: z.enum(['MANY_TO_ONE', 'ONE_TO_MANY', 'ONE_TO_ONE']).optional(),
      timeline: z.object({ title: z.string().min(1), timeProperty: z.string().min(1), notice: z.string().min(1) }).strict().nullable().optional(),
    }).strict()),
  }).strict(),
  page: z.object({
    objectKey,
    rows: z.array(z.object({
      reference: z.object({ objectKey, objectId: z.string().min(1), productVersionId: z.string().min(1) }).strict(),
      properties: z.record(z.string(), scalar),
    }).strict()),
    limit: z.number().int().min(1).max(200),
    offset: z.number().int().min(0).max(10000),
    hasMore: z.boolean(),
  }).strict(),
  structure: z.discriminatedUnion('status', [
    z.object({ status: z.literal('available'), layout: javaLayoutNodeSchema }).strict(),
    z.object({ status: z.literal('not_retained'), layout: z.null() }).strict(),
    z.object({ status: z.literal('parse_failed'), layout: z.null() }).strict(),
  ]).nullable(),
}).strict().superRefine((result, context) => {
  if (result.propertyPresentations && Object.keys(result.propertyPresentations).length) {
    const row = result.page.rows[0];
    if (result.page.rows.length !== 1 || Object.keys(result.propertyPresentations).some((field) =>
      !result.objectType.properties.some((property) => property.key === field && property.type === 'STRING' && !property.identifier)
        || typeof row?.properties[field] !== 'string' || !String(row.properties[field]).trim())) {
      context.addIssue({ code: 'custom', message: '业务呈现必须对应单个授权对象中的非标识文本属性及完整源值。' });
    }
  }
  if (result.relatedMetrics && (result.page.rows.length !== 1 || result.relatedMetrics.some((metric) =>
    !result.objectType.links.some((link) => link.key === metric.relation && link.cardinality === 'ONE_TO_MANY')))) {
    context.addIssue({ code: 'custom', message: '关联统计必须属于所选对象声明的集合关系。' });
  }
  if (result.componentSummary) {
    const summary = result.componentSummary;
    if (result.page.rows.length !== 1 || !summaryObjectKeys.includes(result.page.objectKey)
        || summary.total !== summary.groups.reduce((total, group) => total + group.count, 0)
        || new Set(summary.groups.map((group) => group.chartFamily)).size !== summary.groups.length
        || summary.groups.some((group) => group.chartFamily === null
          ? group.filter.operator !== 'NOT_SET' || group.filter.values.length !== 0
          : group.filter.operator !== 'EQUALS' || group.filter.values.length !== 1 || group.filter.values[0] !== group.chartFamily)) {
      context.addIssue({ code: 'custom', message: '组件构成必须属于单个原型或区域，数量与下钻条件须与分类一致。' });
    }
  }
  if (result.componentGeometry && Object.keys(result.componentGeometry).some((id) => result.page.objectKey !== 'easyv-prototype-component'
      || !result.page.rows.some((row) => row.reference.objectId === id))) {
    context.addIssue({ code: 'custom', message: '组件位置必须属于当前授权页面中的对象。' });
  }
  if (result.objectType.key !== result.page.objectKey) {
    context.addIssue({ code: 'custom', message: '对象声明与页面类型不一致。' });
  }
  if (result.page.rows.some((row) => row.reference.objectKey !== result.page.objectKey)) {
    context.addIssue({ code: 'custom', message: '返回对象引用与页面类型不一致。' });
  }
  if (result.page.rows.length > result.page.limit) {
    context.addIssue({ code: 'custom', message: '返回行数超过分页限制。' });
  }
  if (result.structure !== null && (result.page.objectKey !== 'easyv-prototype-layout' || result.page.rows.length !== 1)) {
    context.addIssue({ code: 'custom', message: '结构只能附在单个版式详情中。' });
  }
});

export const javaObjectReadResultSchema = objectReadResultSchema.safeExtend({ executionId: z.string().min(1) });
export const javaWorkspaceCatalogResultSchema = objectReadResultSchema.safeExtend({ executionId: z.null() });

export type JavaObjectReadRequest = z.infer<typeof javaObjectReadRequestSchema>;
export type JavaObjectReadResult = z.infer<typeof javaObjectReadResultSchema>;
