-- CSP Monitor — audit sync schema (2026-11-29)
-- Run once in the Supabase SQL editor with a role that can create tables.
-- Safe to re-run: every statement is idempotent.

-- ---------------------------------------------------------------------------
-- 1. CSP points: per-CSP business correspondent name
-- ---------------------------------------------------------------------------
ALTER TABLE public.csp_points
    ADD COLUMN IF NOT EXISTS bc_name TEXT NOT NULL DEFAULT '';

-- ---------------------------------------------------------------------------
-- 2. Audits
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.audits (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    audit_code          TEXT NOT NULL UNIQUE,
    csp_id              TEXT NOT NULL,
    audit_date          DATE NOT NULL,
    created_at          BIGINT NOT NULL DEFAULT 0,
    updated_at          BIGINT NOT NULL DEFAULT 0,
    inspector_name      TEXT NOT NULL DEFAULT '',
    inspector_user_id   UUID,
    status              TEXT NOT NULL DEFAULT 'DRAFT',
    completion_percent  INTEGER NOT NULL DEFAULT 0,
    risk_status         TEXT NOT NULL DEFAULT 'UNASSESSED',
    submitted_at        BIGINT,
    review_status       TEXT NOT NULL DEFAULT 'NOT_REVIEWED',
    remarks             TEXT NOT NULL DEFAULT '',
    admin_remarks       TEXT NOT NULL DEFAULT '',
    reviewed_by         TEXT NOT NULL DEFAULT '',
    reviewed_at         BIGINT,
    revision_number     INTEGER NOT NULL DEFAULT 1,
    csp_snapshot        JSONB NOT NULL DEFAULT '{}'::jsonb,
    main_ko_snapshot    JSONB NOT NULL DEFAULT '{}'::jsonb,
    sub_kos_snapshot    JSONB NOT NULL DEFAULT '[]'::jsonb,
    operators_snapshot  JSONB NOT NULL DEFAULT '[]'::jsonb,
    visit_timestamp     BIGINT,
    latitude            DOUBLE PRECISION,
    longitude           DOUBLE PRECISION,
    location_text       TEXT NOT NULL DEFAULT '',
    created_by          UUID,
    deleted_at          BIGINT
);
CREATE INDEX IF NOT EXISTS idx_audits_csp ON public.audits (csp_id);
CREATE INDEX IF NOT EXISTS idx_audits_status ON public.audits (status);
CREATE INDEX IF NOT EXISTS idx_audits_date ON public.audits (audit_date);

CREATE TABLE IF NOT EXISTS public.audit_sections (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    audit_id            UUID NOT NULL REFERENCES public.audits(id) ON DELETE CASCADE,
    section_code        TEXT NOT NULL,
    section_title       TEXT NOT NULL DEFAULT '',
    sort_order          INTEGER NOT NULL DEFAULT 0,
    status              TEXT NOT NULL DEFAULT 'NOT_STARTED',
    completion_percent  INTEGER NOT NULL DEFAULT 0,
    data                JSONB NOT NULL DEFAULT '{}'::jsonb,
    remarks             TEXT NOT NULL DEFAULT '',
    updated_at          BIGINT NOT NULL DEFAULT 0,
    UNIQUE (audit_id, section_code)
);
CREATE INDEX IF NOT EXISTS idx_audit_sections_audit ON public.audit_sections (audit_id);

CREATE TABLE IF NOT EXISTS public.audit_operators (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    audit_id        UUID NOT NULL REFERENCES public.audits(id) ON DELETE CASCADE,
    source_operator_id BIGINT,
    role            TEXT NOT NULL,
    slot_index      INTEGER NOT NULL,
    operator_name   TEXT NOT NULL DEFAULT '',
    contact_number  TEXT NOT NULL DEFAULT '',
    is_active       BOOLEAN NOT NULL DEFAULT TRUE,
    verification    JSONB NOT NULL DEFAULT '{}'::jsonb,
    remarks         TEXT NOT NULL DEFAULT '',
    created_at      BIGINT NOT NULL DEFAULT 0,
    UNIQUE (audit_id, role, slot_index)
);
CREATE INDEX IF NOT EXISTS idx_audit_operators_audit ON public.audit_operators (audit_id);

CREATE TABLE IF NOT EXISTS public.audit_evidence (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    remote_id       TEXT NOT NULL DEFAULT '',
    audit_id        UUID NOT NULL REFERENCES public.audits(id) ON DELETE CASCADE,
    section_code    TEXT NOT NULL DEFAULT '',
    field_key       TEXT NOT NULL DEFAULT '',
    evidence_type   TEXT NOT NULL DEFAULT 'PHOTO',
    storage_path    TEXT NOT NULL DEFAULT '',
    display_name    TEXT NOT NULL DEFAULT '',
    description     TEXT NOT NULL DEFAULT '',
    captured_at     BIGINT NOT NULL DEFAULT 0,
    metadata        JSONB NOT NULL DEFAULT '{}'::jsonb
);
CREATE INDEX IF NOT EXISTS idx_audit_evidence_audit ON public.audit_evidence (audit_id);
CREATE UNIQUE INDEX IF NOT EXISTS idx_audit_evidence_remote
    ON public.audit_evidence (remote_id);

CREATE TABLE IF NOT EXISTS public.audit_revisions (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    audit_id        UUID NOT NULL REFERENCES public.audits(id) ON DELETE CASCADE,
    revision_number INTEGER NOT NULL,
    change_type     TEXT NOT NULL DEFAULT '',
    snapshot        JSONB NOT NULL DEFAULT '{}'::jsonb,
    actor           TEXT NOT NULL DEFAULT '',
    reason          TEXT NOT NULL DEFAULT '',
    created_at      BIGINT NOT NULL DEFAULT 0,
    UNIQUE (audit_id, revision_number)
);
CREATE INDEX IF NOT EXISTS idx_audit_revisions_audit ON public.audit_revisions (audit_id);

CREATE TABLE IF NOT EXISTS public.audit_findings (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    audit_id        UUID NOT NULL REFERENCES public.audits(id) ON DELETE CASCADE,
    csp_id          TEXT NOT NULL,
    finding_code    TEXT NOT NULL,
    section_code    TEXT NOT NULL DEFAULT '',
    source_key      TEXT NOT NULL DEFAULT '',
    title           TEXT NOT NULL,
    description     TEXT NOT NULL DEFAULT '',
    severity        TEXT NOT NULL DEFAULT 'MEDIUM',
    status          TEXT NOT NULL DEFAULT 'OPEN',
    assigned_to     TEXT NOT NULL DEFAULT '',
    due_date        TEXT NOT NULL DEFAULT '',
    opened_by       TEXT NOT NULL DEFAULT '',
    opened_at       BIGINT NOT NULL DEFAULT 0,
    updated_at      BIGINT NOT NULL DEFAULT 0,
    closed_at       BIGINT,
    closure_remarks TEXT NOT NULL DEFAULT '',
    deleted_at      BIGINT,
    UNIQUE (audit_id, finding_code)
);
CREATE INDEX IF NOT EXISTS idx_audit_findings_audit ON public.audit_findings (audit_id);
CREATE INDEX IF NOT EXISTS idx_audit_findings_csp ON public.audit_findings (csp_id);
CREATE INDEX IF NOT EXISTS idx_audit_findings_status ON public.audit_findings (status);

CREATE TABLE IF NOT EXISTS public.audit_finding_actions (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    remote_id       TEXT NOT NULL DEFAULT '',
    finding_id      UUID NOT NULL REFERENCES public.audit_findings(id) ON DELETE CASCADE,
    action          TEXT NOT NULL,
    status          TEXT NOT NULL DEFAULT '',
    remarks         TEXT NOT NULL DEFAULT '',
    actor           TEXT NOT NULL DEFAULT '',
    created_at      BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_audit_finding_actions_finding ON public.audit_finding_actions (finding_id);
CREATE UNIQUE INDEX IF NOT EXISTS idx_audit_finding_actions_remote
    ON public.audit_finding_actions (remote_id);

-- ---------------------------------------------------------------------------
-- 3. Row level security
--    Supervisors reach only their assigned CSPs (supervisor_csps), admins all.
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.csp_monitor_is_admin()
RETURNS BOOLEAN
LANGUAGE sql STABLE
AS $$
    SELECT EXISTS (
        SELECT 1 FROM public.profiles p
        WHERE p.user_id = auth.uid() AND p.role = 'ADMIN'
    );
$$;

CREATE OR REPLACE FUNCTION public.csp_monitor_can_reach_csp(target TEXT)
RETURNS BOOLEAN
LANGUAGE sql STABLE
AS $$
    SELECT public.csp_monitor_is_admin() OR EXISTS (
        SELECT 1 FROM public.supervisor_csps s
        WHERE s.user_id = auth.uid() AND s.csp_id = target
    );
$$;

ALTER TABLE public.audits ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.audit_sections ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.audit_operators ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.audit_evidence ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.audit_revisions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.audit_findings ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.audit_finding_actions ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS audits_scope ON public.audits;
CREATE POLICY audits_scope ON public.audits FOR ALL TO authenticated
    USING (public.csp_monitor_can_reach_csp(csp_id))
    WITH CHECK (public.csp_monitor_can_reach_csp(csp_id));

DROP POLICY IF EXISTS audit_sections_scope ON public.audit_sections;
CREATE POLICY audit_sections_scope ON public.audit_sections FOR ALL TO authenticated
    USING (EXISTS (SELECT 1 FROM public.audits a WHERE a.id = audit_id AND public.csp_monitor_can_reach_csp(a.csp_id)))
    WITH CHECK (EXISTS (SELECT 1 FROM public.audits a WHERE a.id = audit_id AND public.csp_monitor_can_reach_csp(a.csp_id)));

DROP POLICY IF EXISTS audit_operators_scope ON public.audit_operators;
CREATE POLICY audit_operators_scope ON public.audit_operators FOR ALL TO authenticated
    USING (EXISTS (SELECT 1 FROM public.audits a WHERE a.id = audit_id AND public.csp_monitor_can_reach_csp(a.csp_id)))
    WITH CHECK (EXISTS (SELECT 1 FROM public.audits a WHERE a.id = audit_id AND public.csp_monitor_can_reach_csp(a.csp_id)));

DROP POLICY IF EXISTS audit_evidence_scope ON public.audit_evidence;
CREATE POLICY audit_evidence_scope ON public.audit_evidence FOR ALL TO authenticated
    USING (EXISTS (SELECT 1 FROM public.audits a WHERE a.id = audit_id AND public.csp_monitor_can_reach_csp(a.csp_id)))
    WITH CHECK (EXISTS (SELECT 1 FROM public.audits a WHERE a.id = audit_id AND public.csp_monitor_can_reach_csp(a.csp_id)));

DROP POLICY IF EXISTS audit_revisions_scope ON public.audit_revisions;
CREATE POLICY audit_revisions_scope ON public.audit_revisions FOR ALL TO authenticated
    USING (EXISTS (SELECT 1 FROM public.audits a WHERE a.id = audit_id AND public.csp_monitor_can_reach_csp(a.csp_id)))
    WITH CHECK (EXISTS (SELECT 1 FROM public.audits a WHERE a.id = audit_id AND public.csp_monitor_can_reach_csp(a.csp_id)));

DROP POLICY IF EXISTS audit_findings_scope ON public.audit_findings;
CREATE POLICY audit_findings_scope ON public.audit_findings FOR ALL TO authenticated
    USING (public.csp_monitor_can_reach_csp(csp_id))
    WITH CHECK (public.csp_monitor_can_reach_csp(csp_id));

DROP POLICY IF EXISTS audit_finding_actions_scope ON public.audit_finding_actions;
CREATE POLICY audit_finding_actions_scope ON public.audit_finding_actions FOR ALL TO authenticated
    USING (EXISTS (
        SELECT 1 FROM public.audit_findings f
        WHERE f.id = finding_id AND public.csp_monitor_can_reach_csp(f.csp_id)
    ))
    WITH CHECK (EXISTS (
        SELECT 1 FROM public.audit_findings f
        WHERE f.id = finding_id AND public.csp_monitor_can_reach_csp(f.csp_id)
    ));

-- ---------------------------------------------------------------------------
-- 4. Evidence bucket (private)
-- ---------------------------------------------------------------------------
INSERT INTO storage.buckets (id, name, public)
VALUES ('audit-evidence', 'audit-evidence', FALSE)
ON CONFLICT (id) DO NOTHING;

DROP POLICY IF EXISTS audit_evidence_read ON storage.objects;
CREATE POLICY audit_evidence_read ON storage.objects FOR SELECT TO authenticated
    USING (
        bucket_id = 'audit-evidence'
        AND public.csp_monitor_can_reach_csp(split_part(name, '/', 1))
    );

DROP POLICY IF EXISTS audit_evidence_write ON storage.objects;
CREATE POLICY audit_evidence_write ON storage.objects FOR INSERT TO authenticated
    WITH CHECK (
        bucket_id = 'audit-evidence'
        AND public.csp_monitor_can_reach_csp(split_part(name, '/', 1))
    );

DROP POLICY IF EXISTS audit_evidence_delete ON storage.objects;
CREATE POLICY audit_evidence_delete ON storage.objects FOR DELETE TO authenticated
    USING (
        bucket_id = 'audit-evidence'
        AND (public.csp_monitor_is_admin() OR owner = auth.uid())
    );

-- Done. Verify with:
--   select table_name from information_schema.tables
--   where table_schema = 'public' and table_name like 'audit%';
