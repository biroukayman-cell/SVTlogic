-- =============================================================================
-- BioTerre SVT - Schema PostgreSQL complet pour Supabase
-- A exécuter dans : Supabase Dashboard -> SQL Editor -> New Query -> Run
-- =============================================================================

CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- -----------------------------------------------------------------------------
-- 1. TABLES PRINCIPALES
-- -----------------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS public.users (
    id uuid PRIMARY KEY REFERENCES auth.users(id) ON DELETE CASCADE,
    user_id uuid NOT NULL UNIQUE REFERENCES auth.users(id) ON DELETE CASCADE,
    full_name text NOT NULL DEFAULT 'Utilisateur SVT',
    phone_number text NOT NULL DEFAULT '',
    role text NOT NULL DEFAULT 'student' CHECK (role IN ('student', 'teacher')),
    status text NOT NULL DEFAULT 'approved' CHECK (status IN ('pending', 'approved', 'rejected')),
    massar_code text NOT NULL DEFAULT '',
    birth_date text NOT NULL DEFAULT '',
    email text NOT NULL DEFAULT '',
    establishment text NOT NULL DEFAULT '',
    must_change_password boolean NOT NULL DEFAULT false,
    accepted_terms boolean NOT NULL DEFAULT false,
    avatar_url text,
    xp bigint NOT NULL DEFAULT 0,
    streak_days bigint NOT NULL DEFAULT 1,
    last_login_date text NOT NULL DEFAULT '',
    badges text[] NOT NULL DEFAULT '{}'::text[],
    device_id text NOT NULL DEFAULT '',
    device_model text NOT NULL DEFAULT '',
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.establishments (
    id text PRIMARY KEY DEFAULT ('est_' || substr(replace(gen_random_uuid()::text, '-', ''), 1, 8)),
    teacher_id uuid NOT NULL REFERENCES public.users(id) ON DELETE CASCADE,
    teacher_name text NOT NULL DEFAULT 'Professeur',
    name text NOT NULL,
    city text NOT NULL DEFAULT '',
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.classes (
    id text PRIMARY KEY DEFAULT ('cls_' || substr(replace(gen_random_uuid()::text, '-', ''), 1, 8)),
    teacher_id uuid NOT NULL REFERENCES public.users(id) ON DELETE CASCADE,
    teacher_name text NOT NULL DEFAULT 'Professeur',
    name text NOT NULL,
    academic_year text NOT NULL DEFAULT '2025-2026',
    level text NOT NULL DEFAULT 'SVT',
    join_code text NOT NULL UNIQUE,
    establishment_id text NOT NULL DEFAULT '',
    establishment_name text NOT NULL DEFAULT '',
    visible_domains text[] NOT NULL DEFAULT ARRAY[
        'CELL_GENETICS',
        'IMMUNITY',
        'REPRODUCTION',
        'PHYSIOLOGY_IMMUNITY',
        'NERVOUS_MUSCULAR',
        'GEOLOGY',
        'ECOLOGY'
    ]::text[],
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.class_codes (
    id text PRIMARY KEY,
    class_id text NOT NULL REFERENCES public.classes(id) ON DELETE CASCADE,
    class_name text NOT NULL DEFAULT '',
    academic_year text NOT NULL DEFAULT '',
    teacher_id uuid NOT NULL REFERENCES public.users(id) ON DELETE CASCADE,
    teacher_name text NOT NULL DEFAULT 'Professeur',
    is_active boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.enrollments (
    id uuid PRIMARY KEY REFERENCES public.users(id) ON DELETE CASCADE,
    student_id uuid NOT NULL UNIQUE REFERENCES public.users(id) ON DELETE CASCADE,
    class_id text NOT NULL REFERENCES public.classes(id) ON DELETE CASCADE,
    class_name text NOT NULL DEFAULT '',
    teacher_id uuid NOT NULL REFERENCES public.users(id) ON DELETE CASCADE,
    teacher_name text NOT NULL DEFAULT 'Professeur',
    student_name text NOT NULL DEFAULT 'Élève SVT',
    student_phone text NOT NULL DEFAULT '',
    massar_code text NOT NULL DEFAULT '',
    join_code text NOT NULL DEFAULT '',
    status text NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'approved', 'rejected')),
    requested_at timestamptz NOT NULL DEFAULT now(),
    validated_at timestamptz,
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.class_rosters (
    id text PRIMARY KEY,
    class_id text NOT NULL REFERENCES public.classes(id) ON DELETE CASCADE,
    class_name text NOT NULL DEFAULT '',
    teacher_id uuid NOT NULL REFERENCES public.users(id) ON DELETE CASCADE,
    teacher_name text NOT NULL DEFAULT 'Professeur',
    join_code text NOT NULL DEFAULT '',
    full_name text NOT NULL DEFAULT '',
    massar_code text NOT NULL DEFAULT '',
    provisional_password text NOT NULL DEFAULT '',
    student_uid text NOT NULL DEFAULT '',
    qr_payload text NOT NULL DEFAULT '',
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.quizzes (
    id text PRIMARY KEY DEFAULT ('qcm_' || substr(replace(gen_random_uuid()::text, '-', ''), 1, 10)),
    class_id text NOT NULL REFERENCES public.classes(id) ON DELETE CASCADE,
    teacher_id uuid NOT NULL REFERENCES public.users(id) ON DELETE CASCADE,
    title text NOT NULL,
    description text NOT NULL DEFAULT '',
    chapter_svt text NOT NULL DEFAULT 'SVT',
    questions jsonb NOT NULL DEFAULT '[]'::jsonb,
    approved_student_ids text[] NOT NULL DEFAULT '{}'::text[],
    is_published boolean NOT NULL DEFAULT true,
    is_downloadable boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.quiz_attempts (
    id text PRIMARY KEY DEFAULT ('att_' || substr(replace(gen_random_uuid()::text, '-', ''), 1, 12)),
    quiz_id text NOT NULL REFERENCES public.quizzes(id) ON DELETE CASCADE,
    quiz_title text NOT NULL DEFAULT '',
    class_id text NOT NULL REFERENCES public.classes(id) ON DELETE CASCADE,
    teacher_id uuid NOT NULL REFERENCES public.users(id) ON DELETE CASCADE,
    student_id uuid NOT NULL REFERENCES public.users(id) ON DELETE CASCADE,
    student_name text NOT NULL DEFAULT 'Élève',
    score double precision NOT NULL DEFAULT 0,
    max_score double precision NOT NULL DEFAULT 1,
    total_duration_seconds bigint NOT NULL DEFAULT 0,
    answers jsonb NOT NULL DEFAULT '[]'::jsonb,
    completed_at timestamptz NOT NULL DEFAULT now(),
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.resources (
    id text PRIMARY KEY DEFAULT ('res_' || substr(replace(gen_random_uuid()::text, '-', ''), 1, 10)),
    class_id text NOT NULL REFERENCES public.classes(id) ON DELETE CASCADE,
    teacher_id uuid NOT NULL REFERENCES public.users(id) ON DELETE CASCADE,
    title text NOT NULL,
    description text NOT NULL DEFAULT '',
    type text NOT NULL DEFAULT 'pdf' CHECK (type IN ('pdf', 'word', 'image', 'video')),
    file_url text NOT NULL DEFAULT '',
    duration_seconds bigint NOT NULL DEFAULT 0,
    approved_student_ids text[] NOT NULL DEFAULT '{}'::text[],
    is_downloadable boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.video_tracking (
    id text PRIMARY KEY,
    resource_id text NOT NULL REFERENCES public.resources(id) ON DELETE CASCADE,
    class_id text NOT NULL REFERENCES public.classes(id) ON DELETE CASCADE,
    teacher_id uuid NOT NULL REFERENCES public.users(id) ON DELETE CASCADE,
    student_id uuid NOT NULL REFERENCES public.users(id) ON DELETE CASCADE,
    student_name text NOT NULL DEFAULT 'Élève',
    max_position_seconds bigint NOT NULL DEFAULT 0,
    duration_seconds bigint NOT NULL DEFAULT 0,
    watched_percentage double precision NOT NULL DEFAULT 0,
    status text NOT NULL DEFAULT 'not_started' CHECK (status IN ('not_started', 'partial', 'completed')),
    last_watched_at timestamptz NOT NULL DEFAULT now(),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.announcements (
    id text PRIMARY KEY DEFAULT ('ann_' || substr(replace(gen_random_uuid()::text, '-', ''), 1, 10)),
    class_id text NOT NULL REFERENCES public.classes(id) ON DELETE CASCADE,
    teacher_id uuid NOT NULL REFERENCES public.users(id) ON DELETE CASCADE,
    title text NOT NULL,
    content text NOT NULL DEFAULT '',
    attachment_url text,
    approved_student_ids text[] NOT NULL DEFAULT '{}'::text[],
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.private_messages (
    id text PRIMARY KEY DEFAULT ('msg_' || substr(replace(gen_random_uuid()::text, '-', ''), 1, 12)),
    class_id text NOT NULL REFERENCES public.classes(id) ON DELETE CASCADE,
    teacher_id uuid NOT NULL REFERENCES public.users(id) ON DELETE CASCADE,
    student_id uuid NOT NULL REFERENCES public.users(id) ON DELETE CASCADE,
    student_name text NOT NULL DEFAULT 'Élève',
    sender_id uuid NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    sender_role text NOT NULL DEFAULT 'student' CHECK (sender_role IN ('student', 'teacher')),
    content text NOT NULL,
    is_read boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.student_notifications (
    id text PRIMARY KEY DEFAULT ('notif_' || substr(replace(gen_random_uuid()::text, '-', ''), 1, 12)),
    student_id uuid NOT NULL REFERENCES public.users(id) ON DELETE CASCADE,
    teacher_id text NOT NULL DEFAULT '',
    type text NOT NULL DEFAULT 'announcement' CHECK (type IN ('quiz', 'resource', 'announcement', 'badge', 'message', 'enrollment')),
    title text NOT NULL,
    body text NOT NULL DEFAULT '',
    is_read boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.glossary_entries (
    id text PRIMARY KEY DEFAULT ('gloss_' || substr(replace(gen_random_uuid()::text, '-', ''), 1, 8)),
    teacher_id uuid NOT NULL REFERENCES public.users(id) ON DELETE CASCADE,
    teacher_name text NOT NULL DEFAULT 'Professeur',
    domain text NOT NULL DEFAULT 'NERVOUS_MUSCULAR',
    term text NOT NULL,
    definition text NOT NULL,
    key_hint text NOT NULL DEFAULT '',
    keywords text[] NOT NULL DEFAULT '{}'::text[],
    approved_student_ids text[] NOT NULL DEFAULT '{}'::text[],
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.app_updates (
    id text PRIMARY KEY DEFAULT ('upd_' || substr(replace(gen_random_uuid()::text, '-', ''), 1, 10)),
    class_id text NOT NULL REFERENCES public.classes(id) ON DELETE CASCADE,
    teacher_id uuid NOT NULL REFERENCES public.users(id) ON DELETE CASCADE,
    teacher_name text NOT NULL DEFAULT 'Professeur',
    version_code integer NOT NULL DEFAULT 1,
    version_name text NOT NULL DEFAULT '1.0',
    release_notes text NOT NULL DEFAULT '',
    download_url text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

-- -----------------------------------------------------------------------------
-- 2. INDEXES DE PERFORMANCE
-- -----------------------------------------------------------------------------

CREATE INDEX IF NOT EXISTS idx_users_role_status ON public.users (role, status);
CREATE INDEX IF NOT EXISTS idx_users_massar_code ON public.users (massar_code);

CREATE INDEX IF NOT EXISTS idx_establishments_teacher ON public.establishments (teacher_id);
CREATE INDEX IF NOT EXISTS idx_classes_teacher ON public.classes (teacher_id);
CREATE INDEX IF NOT EXISTS idx_classes_join_code ON public.classes (join_code);
CREATE INDEX IF NOT EXISTS idx_class_codes_class_active ON public.class_codes (class_id, is_active);

CREATE INDEX IF NOT EXISTS idx_enrollments_teacher_status ON public.enrollments (teacher_id, status);
CREATE INDEX IF NOT EXISTS idx_enrollments_class_status ON public.enrollments (class_id, status);

CREATE INDEX IF NOT EXISTS idx_class_rosters_teacher_class ON public.class_rosters (teacher_id, class_id);
CREATE INDEX IF NOT EXISTS idx_class_rosters_student_uid ON public.class_rosters (student_uid);

CREATE INDEX IF NOT EXISTS idx_quizzes_class_published ON public.quizzes (class_id, is_published);
CREATE INDEX IF NOT EXISTS idx_quizzes_teacher ON public.quizzes (teacher_id);

CREATE INDEX IF NOT EXISTS idx_quiz_attempts_teacher_quiz ON public.quiz_attempts (teacher_id, quiz_id);
CREATE INDEX IF NOT EXISTS idx_quiz_attempts_student ON public.quiz_attempts (student_id);

CREATE INDEX IF NOT EXISTS idx_resources_class ON public.resources (class_id);
CREATE INDEX IF NOT EXISTS idx_resources_teacher ON public.resources (teacher_id);

CREATE INDEX IF NOT EXISTS idx_video_tracking_teacher ON public.video_tracking (teacher_id);
CREATE INDEX IF NOT EXISTS idx_video_tracking_student ON public.video_tracking (student_id);

CREATE INDEX IF NOT EXISTS idx_announcements_class ON public.announcements (class_id);
CREATE INDEX IF NOT EXISTS idx_announcements_teacher ON public.announcements (teacher_id);

CREATE INDEX IF NOT EXISTS idx_private_messages_teacher_created ON public.private_messages (teacher_id, created_at);
CREATE INDEX IF NOT EXISTS idx_private_messages_student_created ON public.private_messages (student_id, created_at);

CREATE INDEX IF NOT EXISTS idx_student_notifications_student_read ON public.student_notifications (student_id, is_read, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_glossary_entries_teacher ON public.glossary_entries (teacher_id);
CREATE INDEX IF NOT EXISTS idx_glossary_entries_approved_students ON public.glossary_entries USING GIN (approved_student_ids);

CREATE INDEX IF NOT EXISTS idx_app_updates_class_version ON public.app_updates (class_id, version_code DESC);
CREATE INDEX IF NOT EXISTS idx_app_updates_teacher ON public.app_updates (teacher_id);

-- -----------------------------------------------------------------------------
-- 3. FONCTIONS DE SECURITE & TRIGGERS ANTI-ESCALADE
-- -----------------------------------------------------------------------------

CREATE OR REPLACE FUNCTION public.is_admin()
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public, auth
AS $$
    SELECT auth.uid() IS NOT NULL
       AND EXISTS (
           SELECT 1
           FROM auth.users u
           WHERE u.id = auth.uid()
             AND lower(coalesce(u.email, '')) = 'biroukayman@gmail.com'
             AND u.email_confirmed_at IS NOT NULL
       );
$$;

CREATE OR REPLACE FUNCTION public.is_approved_teacher()
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
    SELECT public.is_admin()
        OR EXISTS (
            SELECT 1
            FROM public.users u
            WHERE u.id = auth.uid()
              AND u.role = 'teacher'
              AND u.status = 'approved'
        );
$$;

CREATE OR REPLACE FUNCTION public.is_approved_student_in_class(target_class_id text)
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
    SELECT auth.uid() IS NOT NULL
       AND EXISTS (
           SELECT 1
           FROM public.enrollments e
           WHERE e.student_id = auth.uid()
             AND e.class_id = target_class_id
             AND e.status = 'approved'
       );
$$;

CREATE OR REPLACE FUNCTION public.is_class_owner(target_class_id text)
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
    SELECT public.is_approved_teacher()
       AND EXISTS (
           SELECT 1
           FROM public.classes c
           WHERE c.id = target_class_id
             AND c.teacher_id = auth.uid()
       );
$$;

-- Empêcher tout utilisateur non-admin de modifier lui-même son role, son status ou son user_id
-- et empêcher un élève de réinitialiser lui-même un device_id déjà verrouillé
CREATE OR REPLACE FUNCTION public.protect_users_sensitive_columns()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
BEGIN
    IF public.is_admin() THEN
        RETURN NEW;
    END IF;

    -- Autoriser uniquement un professeur approuvé à réinitialiser le device_id d'un élève inscrit chez lui
    IF auth.uid() IS NOT NULL AND auth.uid() <> OLD.id THEN
        IF public.is_approved_teacher()
           AND OLD.role = 'student'
           AND EXISTS (
               SELECT 1
               FROM public.enrollments e
               WHERE e.student_id = OLD.id
                 AND e.teacher_id = auth.uid()
           )
           AND NEW.role = OLD.role
           AND NEW.status = OLD.status
           AND NEW.user_id = OLD.user_id
           AND NEW.xp = OLD.xp
           AND NEW.badges = OLD.badges
        THEN
            RETURN NEW;
        END IF;
        RAISE EXCEPTION 'Permission denied: cannot modify another user profile';
    END IF;

    -- Auto-protection sur son propre profil
    NEW.user_id := OLD.user_id;
    NEW.role := OLD.role;
    NEW.status := OLD.status;

    -- Un élève peut lier son device_id une première fois (si vide), jamais le changer ni le vider seul
    IF OLD.role = 'student' AND coalesce(OLD.device_id, '') <> '' AND NEW.device_id IS DISTINCT FROM OLD.device_id THEN
        NEW.device_id := OLD.device_id;
        NEW.device_model := OLD.device_model;
    END IF;

    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_protect_users_sensitive_columns ON public.users;
CREATE TRIGGER trg_protect_users_sensitive_columns
    BEFORE UPDATE ON public.users
    FOR EACH ROW
    EXECUTE FUNCTION public.protect_users_sensitive_columns();

-- -----------------------------------------------------------------------------
-- 4. ACTIVATION DE ROW LEVEL SECURITY (RLS)
-- -----------------------------------------------------------------------------

ALTER TABLE public.users ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.establishments ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.classes ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.class_codes ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.enrollments ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.class_rosters ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.quizzes ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.quiz_attempts ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.resources ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.video_tracking ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.announcements ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.private_messages ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.student_notifications ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.glossary_entries ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.app_updates ENABLE ROW LEVEL SECURITY;

-- -----------------------------------------------------------------------------
-- 5. POLITIQUES RLS PAR TABLE
-- -----------------------------------------------------------------------------

-- USERS
DROP POLICY IF EXISTS users_select_policy ON public.users;
CREATE POLICY users_select_policy ON public.users
    FOR SELECT USING (
        id = auth.uid()
        OR public.is_admin()
        OR (
            public.is_approved_teacher()
            AND role = 'student'
            AND EXISTS (
                SELECT 1 FROM public.enrollments e
                WHERE e.student_id = users.id AND e.teacher_id = auth.uid()
            )
        )
    );

DROP POLICY IF EXISTS users_insert_policy ON public.users;
CREATE POLICY users_insert_policy ON public.users
    FOR INSERT WITH CHECK (
        auth.uid() IS NOT NULL
        AND id = auth.uid()
        AND user_id = auth.uid()
        AND (
            (role = 'student' AND status = 'approved')
            OR (role = 'teacher' AND (status = 'pending' OR public.is_admin()))
        )
    );

DROP POLICY IF EXISTS users_update_policy ON public.users;
CREATE POLICY users_update_policy ON public.users
    FOR UPDATE USING (
        id = auth.uid()
        OR public.is_admin()
        OR (
            public.is_approved_teacher()
            AND role = 'student'
            AND EXISTS (
                SELECT 1 FROM public.enrollments e
                WHERE e.student_id = users.id AND e.teacher_id = auth.uid()
            )
        )
    )
    WITH CHECK (
        id = auth.uid()
        OR public.is_admin()
        OR (
            public.is_approved_teacher()
            AND role = 'student'
            AND EXISTS (
                SELECT 1 FROM public.enrollments e
                WHERE e.student_id = users.id AND e.teacher_id = auth.uid()
            )
        )
    );

-- ESTABLISHMENTS
DROP POLICY IF EXISTS establishments_teacher_all ON public.establishments;
CREATE POLICY establishments_teacher_all ON public.establishments
    FOR ALL USING (teacher_id = auth.uid() AND public.is_approved_teacher())
    WITH CHECK (teacher_id = auth.uid() AND public.is_approved_teacher());

-- CLASSES
DROP POLICY IF EXISTS classes_teacher_all ON public.classes;
CREATE POLICY classes_teacher_all ON public.classes
    FOR ALL USING (teacher_id = auth.uid() AND public.is_approved_teacher())
    WITH CHECK (teacher_id = auth.uid() AND public.is_approved_teacher());

DROP POLICY IF EXISTS classes_student_select ON public.classes;
CREATE POLICY classes_student_select ON public.classes
    FOR SELECT USING (public.is_approved_student_in_class(id));

-- CLASS CODES (join_code)
DROP POLICY IF EXISTS class_codes_auth_select ON public.class_codes;
CREATE POLICY class_codes_auth_select ON public.class_codes
    FOR SELECT USING (
        auth.uid() IS NOT NULL AND (is_active = true OR teacher_id = auth.uid())
    );

DROP POLICY IF EXISTS class_codes_teacher_write ON public.class_codes;
CREATE POLICY class_codes_teacher_write ON public.class_codes
    FOR ALL USING (teacher_id = auth.uid() AND public.is_approved_teacher())
    WITH CHECK (teacher_id = auth.uid() AND public.is_approved_teacher());

-- ENROLLMENTS
DROP POLICY IF EXISTS enrollments_select_policy ON public.enrollments;
CREATE POLICY enrollments_select_policy ON public.enrollments
    FOR SELECT USING (
        student_id = auth.uid()
        OR (teacher_id = auth.uid() AND public.is_approved_teacher())
    );

DROP POLICY IF EXISTS enrollments_student_insert ON public.enrollments;
CREATE POLICY enrollments_student_insert ON public.enrollments
    FOR INSERT WITH CHECK (
        student_id = auth.uid()
        AND id = auth.uid()
        AND EXISTS (
            SELECT 1 FROM public.class_codes cc
            WHERE cc.class_id = enrollments.class_id
              AND cc.teacher_id = enrollments.teacher_id
              AND cc.is_active = true
              AND (enrollments.join_code = '' OR cc.id = enrollments.join_code)
        )
        AND (
            status = 'pending'
            OR (
                status = 'approved'
                AND enrollments.join_code <> ''
                AND EXISTS (
                    SELECT 1 FROM public.class_codes cc
                    WHERE cc.id = enrollments.join_code
                      AND cc.class_id = enrollments.class_id
                      AND cc.is_active = true
                )
            )
        )
    );

DROP POLICY IF EXISTS enrollments_teacher_update ON public.enrollments;
CREATE POLICY enrollments_teacher_update ON public.enrollments
    FOR UPDATE USING (teacher_id = auth.uid() AND public.is_approved_teacher())
    WITH CHECK (teacher_id = auth.uid() AND public.is_approved_teacher());

DROP POLICY IF EXISTS enrollments_delete_policy ON public.enrollments;
CREATE POLICY enrollments_delete_policy ON public.enrollments
    FOR DELETE USING (
        student_id = auth.uid()
        OR (teacher_id = auth.uid() AND public.is_approved_teacher())
    );

-- CLASS ROSTERS
DROP POLICY IF EXISTS class_rosters_teacher_all ON public.class_rosters;
CREATE POLICY class_rosters_teacher_all ON public.class_rosters
    FOR ALL USING (teacher_id = auth.uid() AND public.is_approved_teacher())
    WITH CHECK (teacher_id = auth.uid() AND public.is_approved_teacher());

DROP POLICY IF EXISTS class_rosters_student_select ON public.class_rosters;
CREATE POLICY class_rosters_student_select ON public.class_rosters
    FOR SELECT USING (student_uid = auth.uid()::text);

-- QUIZZES
DROP POLICY IF EXISTS quizzes_teacher_all ON public.quizzes;
CREATE POLICY quizzes_teacher_all ON public.quizzes
    FOR ALL USING (teacher_id = auth.uid() AND public.is_approved_teacher())
    WITH CHECK (teacher_id = auth.uid() AND public.is_approved_teacher() AND public.is_class_owner(class_id));

DROP POLICY IF EXISTS quizzes_student_select ON public.quizzes;
CREATE POLICY quizzes_student_select ON public.quizzes
    FOR SELECT USING (
        is_published = true
        AND public.is_approved_student_in_class(class_id)
    );

-- QUIZ ATTEMPTS
DROP POLICY IF EXISTS quiz_attempts_teacher_select_delete ON public.quiz_attempts;
CREATE POLICY quiz_attempts_teacher_select_delete ON public.quiz_attempts
    FOR SELECT USING (teacher_id = auth.uid() AND public.is_approved_teacher());

DROP POLICY IF EXISTS quiz_attempts_teacher_delete ON public.quiz_attempts;
CREATE POLICY quiz_attempts_teacher_delete ON public.quiz_attempts
    FOR DELETE USING (teacher_id = auth.uid() AND public.is_approved_teacher());

DROP POLICY IF EXISTS quiz_attempts_student_select ON public.quiz_attempts;
CREATE POLICY quiz_attempts_student_select ON public.quiz_attempts
    FOR SELECT USING (student_id = auth.uid() AND public.is_approved_student_in_class(class_id));

DROP POLICY IF EXISTS quiz_attempts_student_insert ON public.quiz_attempts;
CREATE POLICY quiz_attempts_student_insert ON public.quiz_attempts
    FOR INSERT WITH CHECK (
        student_id = auth.uid()
        AND public.is_approved_student_in_class(class_id)
    );

-- RESOURCES
DROP POLICY IF EXISTS resources_teacher_all ON public.resources;
CREATE POLICY resources_teacher_all ON public.resources
    FOR ALL USING (teacher_id = auth.uid() AND public.is_approved_teacher())
    WITH CHECK (teacher_id = auth.uid() AND public.is_approved_teacher() AND public.is_class_owner(class_id));

DROP POLICY IF EXISTS resources_student_select ON public.resources;
CREATE POLICY resources_student_select ON public.resources
    FOR SELECT USING (public.is_approved_student_in_class(class_id));

-- VIDEO TRACKING
DROP POLICY IF EXISTS video_tracking_teacher_select ON public.video_tracking;
CREATE POLICY video_tracking_teacher_select ON public.video_tracking
    FOR SELECT USING (teacher_id = auth.uid() AND public.is_approved_teacher());

DROP POLICY IF EXISTS video_tracking_teacher_delete ON public.video_tracking;
CREATE POLICY video_tracking_teacher_delete ON public.video_tracking
    FOR DELETE USING (teacher_id = auth.uid() AND public.is_approved_teacher());

DROP POLICY IF EXISTS video_tracking_student_select ON public.video_tracking;
CREATE POLICY video_tracking_student_select ON public.video_tracking
    FOR SELECT USING (student_id = auth.uid() AND public.is_approved_student_in_class(class_id));

DROP POLICY IF EXISTS video_tracking_student_insert ON public.video_tracking;
CREATE POLICY video_tracking_student_insert ON public.video_tracking
    FOR INSERT WITH CHECK (
        student_id = auth.uid()
        AND public.is_approved_student_in_class(class_id)
    );

DROP POLICY IF EXISTS video_tracking_student_update ON public.video_tracking;
CREATE POLICY video_tracking_student_update ON public.video_tracking
    FOR UPDATE USING (student_id = auth.uid() AND public.is_approved_student_in_class(class_id))
    WITH CHECK (student_id = auth.uid() AND public.is_approved_student_in_class(class_id));

-- ANNOUNCEMENTS
DROP POLICY IF EXISTS announcements_teacher_all ON public.announcements;
CREATE POLICY announcements_teacher_all ON public.announcements
    FOR ALL USING (teacher_id = auth.uid() AND public.is_approved_teacher())
    WITH CHECK (teacher_id = auth.uid() AND public.is_approved_teacher() AND public.is_class_owner(class_id));

DROP POLICY IF EXISTS announcements_student_select ON public.announcements;
CREATE POLICY announcements_student_select ON public.announcements
    FOR SELECT USING (public.is_approved_student_in_class(class_id));

-- PRIVATE MESSAGES (Élève ne peut jamais supprimer)
DROP POLICY IF EXISTS private_messages_teacher_select ON public.private_messages;
CREATE POLICY private_messages_teacher_select ON public.private_messages
    FOR SELECT USING (teacher_id = auth.uid() AND public.is_approved_teacher());

DROP POLICY IF EXISTS private_messages_teacher_insert ON public.private_messages;
CREATE POLICY private_messages_teacher_insert ON public.private_messages
    FOR INSERT WITH CHECK (
        teacher_id = auth.uid()
        AND sender_id = auth.uid()
        AND sender_role = 'teacher'
        AND public.is_approved_teacher()
    );

DROP POLICY IF EXISTS private_messages_teacher_update ON public.private_messages;
CREATE POLICY private_messages_teacher_update ON public.private_messages
    FOR UPDATE USING (teacher_id = auth.uid() AND public.is_approved_teacher())
    WITH CHECK (teacher_id = auth.uid() AND public.is_approved_teacher());

DROP POLICY IF EXISTS private_messages_teacher_delete ON public.private_messages;
CREATE POLICY private_messages_teacher_delete ON public.private_messages
    FOR DELETE USING (teacher_id = auth.uid() AND public.is_approved_teacher());

DROP POLICY IF EXISTS private_messages_student_select ON public.private_messages;
CREATE POLICY private_messages_student_select ON public.private_messages
    FOR SELECT USING (student_id = auth.uid() AND public.is_approved_student_in_class(class_id));

DROP POLICY IF EXISTS private_messages_student_insert ON public.private_messages;
CREATE POLICY private_messages_student_insert ON public.private_messages
    FOR INSERT WITH CHECK (
        student_id = auth.uid()
        AND sender_id = auth.uid()
        AND sender_role = 'student'
        AND public.is_approved_student_in_class(class_id)
        AND EXISTS (
            SELECT 1 FROM public.enrollments e
            WHERE e.student_id = auth.uid()
              AND e.class_id = private_messages.class_id
              AND e.teacher_id = private_messages.teacher_id
              AND e.status = 'approved'
        )
    );

DROP POLICY IF EXISTS private_messages_student_update ON public.private_messages;
CREATE POLICY private_messages_student_update ON public.private_messages
    FOR UPDATE USING (student_id = auth.uid() AND sender_role = 'teacher' AND public.is_approved_student_in_class(class_id))
    WITH CHECK (student_id = auth.uid() AND sender_role = 'teacher');

-- STUDENT NOTIFICATIONS
DROP POLICY IF EXISTS student_notifications_student_select ON public.student_notifications;
CREATE POLICY student_notifications_student_select ON public.student_notifications
    FOR SELECT USING (student_id = auth.uid());

DROP POLICY IF EXISTS student_notifications_student_update ON public.student_notifications;
CREATE POLICY student_notifications_student_update ON public.student_notifications
    FOR UPDATE USING (student_id = auth.uid())
    WITH CHECK (student_id = auth.uid());

DROP POLICY IF EXISTS student_notifications_insert_policy ON public.student_notifications;
CREATE POLICY student_notifications_insert_policy ON public.student_notifications
    FOR INSERT WITH CHECK (
        (student_id = auth.uid() AND type = 'badge')
        OR (
            public.is_approved_teacher()
            AND teacher_id = auth.uid()::text
        )
    );

-- GLOSSARY ENTRIES
DROP POLICY IF EXISTS glossary_entries_teacher_all ON public.glossary_entries;
CREATE POLICY glossary_entries_teacher_all ON public.glossary_entries
    FOR ALL USING (teacher_id = auth.uid() AND public.is_approved_teacher())
    WITH CHECK (teacher_id = auth.uid() AND public.is_approved_teacher());

DROP POLICY IF EXISTS glossary_entries_student_select ON public.glossary_entries;
CREATE POLICY glossary_entries_student_select ON public.glossary_entries
    FOR SELECT USING (
        auth.uid() IS NOT NULL
        AND (
            auth.uid()::text = ANY(approved_student_ids)
            OR EXISTS (
                SELECT 1 FROM public.enrollments e
                WHERE e.student_id = auth.uid()
                  AND e.teacher_id = glossary_entries.teacher_id
                  AND e.status = 'approved'
            )
        )
    );

-- APP UPDATES
DROP POLICY IF EXISTS app_updates_teacher_all ON public.app_updates;
CREATE POLICY app_updates_teacher_all ON public.app_updates
    FOR ALL USING (teacher_id = auth.uid() AND public.is_approved_teacher())
    WITH CHECK (teacher_id = auth.uid() AND public.is_approved_teacher() AND public.is_class_owner(class_id));

DROP POLICY IF EXISTS app_updates_student_select ON public.app_updates;
CREATE POLICY app_updates_student_select ON public.app_updates
    FOR SELECT USING (public.is_approved_student_in_class(class_id));

-- -----------------------------------------------------------------------------
-- 6. REALTIME (STRICTEMENT LIMITE A MESSAGERIE, NOTIFICATIONS & INSCRIPTIONS)
-- -----------------------------------------------------------------------------

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_publication_tables
        WHERE pubname = 'supabase_realtime' AND schemaname = 'public' AND tablename = 'private_messages'
    ) THEN
        ALTER PUBLICATION supabase_realtime ADD TABLE public.private_messages;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_publication_tables
        WHERE pubname = 'supabase_realtime' AND schemaname = 'public' AND tablename = 'student_notifications'
    ) THEN
        ALTER PUBLICATION supabase_realtime ADD TABLE public.student_notifications;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_publication_tables
        WHERE pubname = 'supabase_realtime' AND schemaname = 'public' AND tablename = 'enrollments'
    ) THEN
        ALTER PUBLICATION supabase_realtime ADD TABLE public.enrollments;
    END IF;
END $$;

-- -----------------------------------------------------------------------------
-- 7. STORAGE BUCKET (FICHIERS DE COURS PDF / WORD / IMAGES / VIDEOS)
-- -----------------------------------------------------------------------------

INSERT INTO storage.buckets (id, name, public, file_size_limit)
VALUES ('course-resources', 'course-resources', true, 52428800)
ON CONFLICT (id) DO UPDATE SET public = true, file_size_limit = 52428800;

DROP POLICY IF EXISTS course_resources_public_read ON storage.objects;
CREATE POLICY course_resources_public_read ON storage.objects
    FOR SELECT USING (bucket_id = 'course-resources');

DROP POLICY IF EXISTS course_resources_teacher_insert ON storage.objects;
CREATE POLICY course_resources_teacher_insert ON storage.objects
    FOR INSERT WITH CHECK (
        bucket_id = 'course-resources'
        AND public.is_approved_teacher()
        AND (storage.foldername(name))[1] = auth.uid()::text
    );

DROP POLICY IF EXISTS course_resources_teacher_delete ON storage.objects;
CREATE POLICY course_resources_teacher_delete ON storage.objects
    FOR DELETE USING (
        bucket_id = 'course-resources'
        AND public.is_approved_teacher()
        AND (storage.foldername(name))[1] = auth.uid()::text
    );

-- -----------------------------------------------------------------------------
-- 8. DROITS D'ACCES POSTGRESQL (PRE-REQUIS AVANT RLS) & RECHARGEMENT DU CACHE
-- -----------------------------------------------------------------------------

GRANT USAGE ON SCHEMA public TO anon, authenticated, service_role;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO authenticated;
GRANT ALL ON ALL TABLES IN SCHEMA public TO service_role;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO authenticated, service_role;
GRANT EXECUTE ON FUNCTION public.is_admin() TO authenticated;
GRANT EXECUTE ON FUNCTION public.is_approved_teacher() TO authenticated;
GRANT EXECUTE ON FUNCTION public.is_approved_student_in_class(text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.is_class_owner(text) TO authenticated;

NOTIFY pgrst, 'reload schema';

