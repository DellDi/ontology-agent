package com.dip3.ontologyagent.easyv.internal.domain;

import com.dip3.ontologyagent.toolregistry.api.ToolRegistry;
import com.dip3.ontologyagent.toolregistry.api.ToolRegistry.Access;
import com.dip3.ontologyagent.toolregistry.api.ToolRegistry.Input;
import com.dip3.ontologyagent.toolregistry.api.ToolRegistry.Tool;
import java.util.List;
import java.util.Set;

public final class EasyVToolCatalog {
  public static final String METRICS = "query_metrics";
  public static final String SQL_TEMPLATE = "query_template";
  public static final ToolRegistry REGISTRY = new ToolRegistry(List.of(
      new Tool(METRICS, 1, "执行指标查询", "{intent: 查询意图, handle?: 已知对象句柄}", "授权范围内的聚合指标证据",
          Access.SEMANTIC, true, List.of(new Input(Set.of("intent"), Set.of("handle")))),
      new Tool("query_objects", 1, "读取对象列表",
          "{objectKey, filters?: [{member,operator,values（TIME 须为带时区偏移的 ISO-8601 时间戳，如 2026-11-21T00:00:00+08:00）}], order?: [{member,direction}], limit?: 1..50, offset?: 0..10000}",
          "授权对象、可复用句柄及分页状态", Access.OBJECT, false,
          List.of(new Input(Set.of("objectKey"), Set.of("filters", "order", "limit", "offset")))),
      new Tool("read_object", 1, "读取对象详情", "{handle}", "已知对象的已授权属性", Access.OBJECT, false,
          List.of(exact("handle"))),
      new Tool("traverse_objects", 1, "穿透对象关系", "{handle, relation, filters?, order?, limit?, offset?}",
          "沿已声明关系读取的授权对象、句柄及分页状态", Access.OBJECT, false,
          List.of(new Input(Set.of("handle", "relation"), Set.of("filters", "order", "limit", "offset")))),
      new Tool("assess_scheme", 1, "评估区域方案", "{handle: 区域对象句柄}", "区域方案与适配依据", Access.REVIEW, false,
          List.of(exact("handle"))),
      new Tool("inspect_block_improvement", 1, "读取块内改造依据",
          "{handle: 区域对象句柄} 或 {handles: 1..50 个不重复的区域句柄}；读取块目的、全部指标语义和图形，供改造诊断；单块读取另提供同数量方案",
          "各区域的指标语义与候选方案证据", Access.REVIEW, false, List.of(exact("handle"), exact("handles"))),
      new Tool("preview_block_improvement", 1, "检查块内改造提案",
          """
          {handle, schemeId: inspect 返回的方案, choices:[{componentId: inspect 返回的组件, chartFamily: inspect.chartTypes 的 key（保持图形则复制组件当前 chartFamily，不能填中文显示名）, slotIndex: 该方案槽位序号, reason}], diagnosis:{themeFit,metricChartFit,composition}, limitations:[], title?: 新标题, purpose?: 新用途}; 仅改文案时省略 schemeId 并用 choices:[]，保留原图形、指标与位置；必须先 inspect；只生成尚未应用的提案。批量选屏时仅改文案必须改用 {handle,textFields:["title","purpose"]}，只支持已读单指标块，由系统按指标名称/含义原文生成候选与对照依据，不传自拟文案、diagnosis 或 limitations；批量图形提案不能同时改文案
          """.strip(),
          "可对照的未应用提案", Access.REVIEW, false,
          List.of(exact("handle", "textFields"), new Input(Set.of("handle"),
              Set.of("schemeId", "choices", "diagnosis", "limitations", "title", "purpose")))),
      new Tool(SQL_TEMPLATE, 1, "执行已审核专题查询", "{templateId}", "选定对象范围内的类型化专题证据",
          Access.SELECTED_SCOPE, true, List.of(exact("templateId")))));

  private EasyVToolCatalog() {}

  private static Input exact(String... fields) {
    return new Input(Set.of(fields), Set.of());
  }
}
