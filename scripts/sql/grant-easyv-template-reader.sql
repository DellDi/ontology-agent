-- 由平台库管理员向已创建的专用 LOGIN 角色授权。通过 psql -v role=角色名 传入。
-- 查询模板所需列与本体展开的成员资格、范围约束一致。
\set ON_ERROR_STOP on
BEGIN;
GRANT USAGE ON SCHEMA facts TO :"role";
GRANT SELECT (product_version_id, app_id, user_id, is_deleted)
  ON facts.easyv_ai_application TO :"role";
GRANT SELECT (product_version_id, source_id, app_id, block_id, component_id, chart_family, scene_type)
  ON facts.easyv_prototype_component TO :"role";
GRANT SELECT (product_version_id, source_id, app_id, block_id, page_title, block_title)
  ON facts.easyv_prototype_block TO :"role";
GRANT SELECT (product_version_id, chart_type, chart_family, status)
  ON facts.easyv_chart_type TO :"role";
GRANT SELECT (product_version_id, scene_type, chart_type, priority)
  ON facts.easyv_chart_priority TO :"role";
COMMIT;
