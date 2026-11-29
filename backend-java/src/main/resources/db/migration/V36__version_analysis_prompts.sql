CREATE TABLE IF NOT EXISTS platform.prompt_template_versions (
    prompt_key text NOT NULL,
    version integer NOT NULL CHECK (version > 0),
    ontology_version_id text NOT NULL,
    content text NOT NULL CHECK (length(content) BETWEEN 1 AND 4000),
    created_by text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (prompt_key, version)
);

CREATE TABLE IF NOT EXISTS platform.prompt_templates (
    prompt_key text PRIMARY KEY,
    required_variables text[] NOT NULL,
    active_version integer NOT NULL,
    FOREIGN KEY (prompt_key, active_version)
        REFERENCES platform.prompt_template_versions (prompt_key, version)
);

-- The canonical ontology is bootstrapped after migrations. Runtime checks its exact version.
INSERT INTO platform.prompt_template_versions
    (prompt_key, version, ontology_version_id, content, created_by)
VALUES ('easyv-chart-recommendation-planner', 1, 'ontology-java-multidomain-v2',
    '用户要求核对已选大屏的实际用图和当前推荐时使用 {{templateId}}。按组件留存场景对照，场景未知或未配置规则时保留原状态。',
    'migration')
ON CONFLICT (prompt_key, version) DO NOTHING;

INSERT INTO platform.prompt_templates (prompt_key, required_variables, active_version)
VALUES ('easyv-chart-recommendation-planner', ARRAY['templateId'], 1)
ON CONFLICT (prompt_key) DO NOTHING;
