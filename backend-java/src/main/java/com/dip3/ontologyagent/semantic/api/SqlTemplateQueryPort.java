package com.dip3.ontologyagent.semantic.api;

import java.util.List;
import java.util.Map;
import java.util.Set;

public interface SqlTemplateQueryPort {
  /** 专用只读连接配置完成后，规划器才可公开查询工具。 */
  boolean available();

  /** sourceFilters 是服务端根据已选对象与参数生成的逻辑属性过滤。 */
  Result execute(SqlTemplate template, SemanticQueryPort.AccessContext access,
                 Map<String, List<QueryIntent.Filter>> sourceFilters);

  record Result(List<Map<String, Object>> rows, Set<String> products) {
    public Result {
      rows = List.copyOf(rows);
      products = Set.copyOf(products);
    }
  }
}
