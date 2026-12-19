"""Async SQLite persistence layer configured for 1 GB RAM (WAL + bounded cache + FTS5)."""

from contextlib import asynccontextmanager
from pathlib import Path
from typing import AsyncIterator

import aiosqlite


MIGRATIONS: list[tuple[int, str]] = [
    (
        1,
        """
        CREATE TABLE IF NOT EXISTS users (
            id TEXT PRIMARY KEY,
            username TEXT NOT NULL UNIQUE,
            password_hash TEXT NOT NULL,
            role TEXT NOT NULL DEFAULT 'owner',
            created_at TEXT NOT NULL
        );

        CREATE TABLE IF NOT EXISTS sessions (
            id TEXT PRIMARY KEY,
            user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
            csrf_token TEXT NOT NULL,
            expires_at INTEGER NOT NULL,
            created_at TEXT NOT NULL
        );
        CREATE INDEX IF NOT EXISTS idx_sessions_user ON sessions(user_id);

        CREATE TABLE IF NOT EXISTS conversations (
            id TEXT PRIMARY KEY,
            user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
            title TEXT NOT NULL,
            selected_model TEXT NOT NULL DEFAULT 'auto',
            pinned_model_id TEXT,
            created_at TEXT NOT NULL,
            updated_at TEXT NOT NULL
        );
        CREATE INDEX IF NOT EXISTS idx_conversations_user_updated
            ON conversations(user_id, updated_at DESC);

        CREATE TABLE IF NOT EXISTS messages (
            id TEXT PRIMARY KEY,
            conversation_id TEXT NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
            role TEXT NOT NULL CHECK (role IN ('system', 'user', 'assistant', 'tool')),
            content_text TEXT NOT NULL DEFAULT '',
            model_id TEXT,
            status TEXT NOT NULL DEFAULT 'completed'
                CHECK (status IN ('streaming', 'completed', 'cancelled', 'partial_interrupted', 'failed')),
            error_code TEXT,
            error_detail TEXT,
            token_usage_json TEXT,
            created_at TEXT NOT NULL,
            updated_at TEXT NOT NULL
        );
        CREATE INDEX IF NOT EXISTS idx_messages_conv_created
            ON messages(conversation_id, created_at ASC);

        CREATE VIRTUAL TABLE IF NOT EXISTS messages_fts USING fts5(
            message_id UNINDEXED,
            conversation_id UNINDEXED,
            content_text
        );

        CREATE TRIGGER IF NOT EXISTS trg_messages_fts_insert AFTER INSERT ON messages
        WHEN new.content_text != '' BEGIN
            INSERT INTO messages_fts(message_id, conversation_id, content_text)
            VALUES (new.id, new.conversation_id, new.content_text);
        END;

        CREATE TRIGGER IF NOT EXISTS trg_messages_fts_update AFTER UPDATE OF content_text ON messages
        BEGIN
            DELETE FROM messages_fts WHERE message_id = old.id;
            INSERT INTO messages_fts(message_id, conversation_id, content_text)
            SELECT new.id, new.conversation_id, new.content_text WHERE new.content_text != '';
        END;

        CREATE TRIGGER IF NOT EXISTS trg_messages_fts_delete AFTER DELETE ON messages
        BEGIN
            DELETE FROM messages_fts WHERE message_id = old.id;
        END;

        CREATE TABLE IF NOT EXISTS attachments (
            id TEXT PRIMARY KEY,
            user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
            conversation_id TEXT REFERENCES conversations(id) ON DELETE SET NULL,
            message_id TEXT REFERENCES messages(id) ON DELETE SET NULL,
            filename TEXT NOT NULL,
            mime_type TEXT NOT NULL,
            byte_size INTEGER NOT NULL,
            width INTEGER,
            height INTEGER,
            storage_path TEXT NOT NULL,
            nim_compressed_path TEXT,
            sha256 TEXT NOT NULL,
            created_at TEXT NOT NULL
        );
        CREATE INDEX IF NOT EXISTS idx_attachments_msg ON attachments(message_id);

        CREATE TABLE IF NOT EXISTS model_registry (
            model_id TEXT PRIMARY KEY,
            provider_id TEXT NOT NULL DEFAULT 'nvidia_nim',
            display_name TEXT NOT NULL,
            supports_vision INTEGER NOT NULL DEFAULT 0,
            supports_tool_calling INTEGER NOT NULL DEFAULT 0,
            supports_structured_json INTEGER NOT NULL DEFAULT 0,
            supports_streaming INTEGER NOT NULL DEFAULT 1,
            context_window_tokens INTEGER NOT NULL DEFAULT 128000,
            max_images_per_prompt INTEGER NOT NULL DEFAULT 0,
            max_inline_image_kb INTEGER NOT NULL DEFAULT 175,
            tier_priority INTEGER NOT NULL DEFAULT 50,
            status TEXT NOT NULL DEFAULT 'active'
                CHECK (status IN ('active', 'disabled', 'deprecated', 'unverified')),
            circuit_state TEXT NOT NULL DEFAULT 'CLOSED'
                CHECK (circuit_state IN ('CLOSED', 'OPEN', 'HALF_OPEN')),
            consecutive_failures INTEGER NOT NULL DEFAULT 0,
            cooldown_until INTEGER NOT NULL DEFAULT 0,
            ewma_ttft_ms REAL,
            ewma_total_ms REAL,
            last_probe_at INTEGER NOT NULL DEFAULT 0,
            last_success_at INTEGER NOT NULL DEFAULT 0,
            last_http_status INTEGER,
            last_error_code TEXT
        );

        CREATE TABLE IF NOT EXISTS provider_health_logs (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            request_id TEXT NOT NULL,
            provider_id TEXT NOT NULL,
            model_id TEXT NOT NULL,
            probe_type TEXT NOT NULL DEFAULT 'inference',
            has_images INTEGER NOT NULL DEFAULT 0,
            payload_kb INTEGER NOT NULL DEFAULT 0,
            ttft_ms INTEGER,
            total_duration_ms INTEGER,
            http_status INTEGER,
            outcome TEXT NOT NULL,
            created_at INTEGER NOT NULL
        );
        CREATE INDEX IF NOT EXISTS idx_health_logs_created ON provider_health_logs(created_at DESC);

        CREATE TABLE IF NOT EXISTS audit_logs (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            user_id TEXT,
            action TEXT NOT NULL,
            resource TEXT,
            outcome TEXT NOT NULL,
            detail TEXT,
            created_at TEXT NOT NULL
        );

        CREATE TABLE IF NOT EXISTS settings (
            key TEXT PRIMARY KEY,
            value_json TEXT NOT NULL,
            updated_at TEXT NOT NULL
        );
        """,
    ),
    (
        2,
        """
        CREATE TABLE IF NOT EXISTS memory_items (
            id TEXT PRIMARY KEY,
            user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
            category TEXT NOT NULL DEFAULT 'fact'
                CHECK (category IN ('profile', 'preference', 'project', 'fact', 'task_note')),
            mem_key TEXT NOT NULL,
            value_text TEXT NOT NULL,
            tags TEXT NOT NULL DEFAULT '',
            confidence REAL NOT NULL DEFAULT 1.0,
            pinned INTEGER NOT NULL DEFAULT 0,
            source_conversation_id TEXT REFERENCES conversations(id) ON DELETE SET NULL,
            access_count INTEGER NOT NULL DEFAULT 0,
            last_accessed_at TEXT,
            created_at TEXT NOT NULL,
            updated_at TEXT NOT NULL
        );
        CREATE UNIQUE INDEX IF NOT EXISTS idx_memory_user_cat_key
            ON memory_items(user_id, category, mem_key);
        CREATE INDEX IF NOT EXISTS idx_memory_user_pinned
            ON memory_items(user_id, pinned DESC, updated_at DESC);

        CREATE VIRTUAL TABLE IF NOT EXISTS memory_fts USING fts5(
            memory_id UNINDEXED,
            user_id UNINDEXED,
            category UNINDEXED,
            mem_key,
            value_text,
            tags
        );

        CREATE TRIGGER IF NOT EXISTS trg_memory_fts_insert AFTER INSERT ON memory_items
        BEGIN
            INSERT INTO memory_fts(memory_id, user_id, category, mem_key, value_text, tags)
            VALUES (new.id, new.user_id, new.category, new.mem_key, new.value_text, new.tags);
        END;

        CREATE TRIGGER IF NOT EXISTS trg_memory_fts_update AFTER UPDATE OF mem_key, value_text, tags, category ON memory_items
        BEGIN
            DELETE FROM memory_fts WHERE memory_id = old.id;
            INSERT INTO memory_fts(memory_id, user_id, category, mem_key, value_text, tags)
            VALUES (new.id, new.user_id, new.category, new.mem_key, new.value_text, new.tags);
        END;

        CREATE TRIGGER IF NOT EXISTS trg_memory_fts_delete AFTER DELETE ON memory_items
        BEGIN
            DELETE FROM memory_fts WHERE memory_id = old.id;
        END;
        """,
    ),
    (
        3,
        """
        CREATE TABLE IF NOT EXISTS tasks (
            id TEXT PRIMARY KEY,
            conversation_id TEXT NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
            user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
            goal_text TEXT NOT NULL,
            pinned_model_id TEXT,
            status TEXT NOT NULL DEFAULT 'running'
                CHECK (status IN ('running', 'waiting_approval', 'completed', 'failed', 'cancelled', 'paused_provider_unavailable')),
            plan_json TEXT,
            messages_snapshot_json TEXT,
            step_count INTEGER NOT NULL DEFAULT 0,
            max_steps INTEGER NOT NULL DEFAULT 12,
            final_summary TEXT,
            error_detail TEXT,
            created_at TEXT NOT NULL,
            updated_at TEXT NOT NULL
        );
        CREATE INDEX IF NOT EXISTS idx_tasks_conv_created ON tasks(conversation_id, created_at DESC);

        CREATE TABLE IF NOT EXISTS task_steps (
            id TEXT PRIMARY KEY,
            task_id TEXT NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,
            step_no INTEGER NOT NULL,
            phase TEXT NOT NULL CHECK (phase IN ('plan', 'act', 'observe', 'verify', 'compact')),
            tool_name TEXT,
            tool_args_json TEXT,
            tool_output_text TEXT,
            policy_tier INTEGER NOT NULL DEFAULT 1,
            status TEXT NOT NULL DEFAULT 'completed',
            duration_ms INTEGER NOT NULL DEFAULT 0,
            created_at TEXT NOT NULL
        );
        CREATE INDEX IF NOT EXISTS idx_task_steps_task ON task_steps(task_id, step_no ASC);

        CREATE TABLE IF NOT EXISTS approval_requests (
            id TEXT PRIMARY KEY,
            task_id TEXT NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,
            user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
            tool_call_id TEXT NOT NULL,
            tool_name TEXT NOT NULL,
            args_json TEXT NOT NULL,
            summary TEXT NOT NULL,
            hmac_token_hash TEXT NOT NULL,
            decision TEXT NOT NULL DEFAULT 'pending'
                CHECK (decision IN ('pending', 'approved', 'denied', 'expired')),
            expires_at INTEGER NOT NULL,
            decided_at TEXT,
            created_at TEXT NOT NULL
        );
        CREATE INDEX IF NOT EXISTS idx_approvals_task ON approval_requests(task_id, decision);

        CREATE TABLE IF NOT EXISTS artifacts (
            id TEXT PRIMARY KEY,
            task_id TEXT REFERENCES tasks(id) ON DELETE SET NULL,
            conversation_id TEXT REFERENCES conversations(id) ON DELETE SET NULL,
            user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
            filename TEXT NOT NULL,
            rel_path TEXT NOT NULL,
            mime_type TEXT NOT NULL,
            byte_size INTEGER NOT NULL,
            created_at TEXT NOT NULL
        );
        CREATE INDEX IF NOT EXISTS idx_artifacts_user ON artifacts(user_id, created_at DESC);
        """,
    ),
    (
        4,
        """
        ALTER TABLE users ADD COLUMN recovery_code_hash TEXT;
        ALTER TABLE conversations ADD COLUMN session_summary TEXT NOT NULL DEFAULT '';
        """,
    ),
    (
        5,
        """
        ALTER TABLE messages ADD COLUMN thinking_text TEXT NOT NULL DEFAULT '';
        ALTER TABLE messages ADD COLUMN references_json TEXT NOT NULL DEFAULT '[]';
        ALTER TABLE messages ADD COLUMN tool_runs_json TEXT NOT NULL DEFAULT '[]';
        """,
    ),
    (
        6,
        """
        CREATE TABLE IF NOT EXISTS user_extensions (
            user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
            system_prompt TEXT NOT NULL DEFAULT '',
            default_mode TEXT NOT NULL DEFAULT 'agent' CHECK (default_mode IN ('chat', 'agent')),
            quiz_enabled INTEGER NOT NULL DEFAULT 1,
            mcp_servers_json TEXT NOT NULL DEFAULT '[]',
            plugins_json TEXT NOT NULL DEFAULT '[]',
            updated_at TEXT NOT NULL
        );
        """,
    ),
    (
        7,
        """
        CREATE TABLE IF NOT EXISTS user_api_keys (
            user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
            provider_id TEXT NOT NULL DEFAULT 'nvidia_nim',
            key_hash TEXT NOT NULL,
            encrypted_key TEXT NOT NULL,
            masked_hint TEXT NOT NULL,
            created_at TEXT NOT NULL,
            updated_at TEXT NOT NULL,
            last_validated_at TEXT
        );

        ALTER TABLE attachments ADD COLUMN expires_at INTEGER;
        ALTER TABLE artifacts ADD COLUMN expires_at INTEGER;

        CREATE INDEX IF NOT EXISTS idx_attachments_expires ON attachments(expires_at);
        CREATE INDEX IF NOT EXISTS idx_artifacts_expires ON artifacts(expires_at);
        """,
    ),
    (
        8,
        """
        CREATE TABLE IF NOT EXISTS user_personas (
            user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
            persona_id TEXT NOT NULL,
            name TEXT NOT NULL,
            is_built_in INTEGER NOT NULL DEFAULT 0,
            raw_markdown TEXT NOT NULL,
            updated_at TEXT NOT NULL,
            PRIMARY KEY (user_id, persona_id)
        );

        CREATE TABLE IF NOT EXISTS persona_evolution_log (
            id TEXT PRIMARY KEY,
            user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
            persona_id TEXT NOT NULL,
            slider_key TEXT NOT NULL,
            old_val REAL NOT NULL,
            new_val REAL NOT NULL,
            reason TEXT NOT NULL,
            status TEXT NOT NULL CHECK (status IN ('applied', 'pending', 'rejected', 'reverted')),
            created_at TEXT NOT NULL
        );
        CREATE INDEX IF NOT EXISTS idx_persona_evo_user_persona
            ON persona_evolution_log(user_id, persona_id, created_at DESC);

        CREATE TABLE IF NOT EXISTS user_model_metrics (
            user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
            model_id TEXT NOT NULL REFERENCES model_registry(model_id) ON DELETE CASCADE,
            status TEXT NOT NULL DEFAULT 'active'
                CHECK (status IN ('active', 'disabled', 'deprecated', 'unverified')),
            circuit_state TEXT NOT NULL DEFAULT 'CLOSED'
                CHECK (circuit_state IN ('CLOSED', 'OPEN', 'HALF_OPEN')),
            consecutive_failures INTEGER NOT NULL DEFAULT 0,
            cooldown_until INTEGER NOT NULL DEFAULT 0,
            ewma_ttft_ms REAL,
            ewma_total_ms REAL,
            last_probe_at INTEGER NOT NULL DEFAULT 0,
            last_success_at INTEGER NOT NULL DEFAULT 0,
            last_http_status INTEGER,
            last_error_code TEXT,
            PRIMARY KEY (user_id, model_id)
        );

        ALTER TABLE provider_health_logs ADD COLUMN user_id TEXT;
        CREATE INDEX IF NOT EXISTS idx_health_logs_user_created
            ON provider_health_logs(user_id, created_at DESC);
        CREATE UNIQUE INDEX IF NOT EXISTS idx_single_owner
            ON users(role) WHERE role = 'owner';
        """,
    ),
    (
        9,
        """
        ALTER TABLE messages ADD COLUMN parent_message_id TEXT;
        ALTER TABLE messages ADD COLUMN branch_group_id TEXT;
        ALTER TABLE messages ADD COLUMN branch_index INTEGER NOT NULL DEFAULT 0;
        ALTER TABLE messages ADD COLUMN is_active_branch INTEGER NOT NULL DEFAULT 1;
        ALTER TABLE messages ADD COLUMN prompt_tree_json TEXT;
        CREATE INDEX IF NOT EXISTS idx_messages_parent
            ON messages(conversation_id, parent_message_id);
        CREATE INDEX IF NOT EXISTS idx_messages_branch_group
            ON messages(conversation_id, branch_group_id, branch_index);
        """,
    ),
    (
        10,
        """
        CREATE TABLE IF NOT EXISTS user_tasks_notes (
            id TEXT PRIMARY KEY,
            user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
            kind TEXT NOT NULL DEFAULT 'task' CHECK (kind IN ('task', 'note', 'event')),
            title TEXT NOT NULL,
            body TEXT NOT NULL DEFAULT '',
            status TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'done', 'archived')),
            due_at TEXT NOT NULL DEFAULT '',
            tags TEXT NOT NULL DEFAULT '',
            created_at TEXT NOT NULL,
            updated_at TEXT NOT NULL
        );
        CREATE INDEX IF NOT EXISTS idx_tasks_notes_user
            ON user_tasks_notes(user_id, kind, status, updated_at DESC);

        CREATE TABLE IF NOT EXISTS plugin_execution_logs (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
            plugin_id TEXT NOT NULL,
            tool_name TEXT NOT NULL,
            status TEXT NOT NULL CHECK (status IN ('ok', 'error', 'timeout', 'blocked')),
            latency_ms INTEGER NOT NULL DEFAULT 0,
            error_message TEXT NOT NULL DEFAULT '',
            executed_at TEXT NOT NULL
        );
        CREATE INDEX IF NOT EXISTS idx_plugin_logs_user
            ON plugin_execution_logs(user_id, plugin_id, executed_at DESC);
        """,
    ),
]


async def configure_connection(conn: aiosqlite.Connection) -> None:
    """Apply 1 GB RAM safe SQLite pragmas on every connection."""
    conn.row_factory = aiosqlite.Row
    await conn.execute("PRAGMA journal_mode = WAL;")
    await conn.execute("PRAGMA synchronous = NORMAL;")
    await conn.execute("PRAGMA foreign_keys = ON;")
    await conn.execute("PRAGMA busy_timeout = 5000;")
    await conn.execute("PRAGMA cache_size = -8000;")  # 8 MiB max page cache
    await conn.execute("PRAGMA mmap_size = 0;")       # Prevent virtual memory bloat on 1 GB VM
    await conn.execute("PRAGMA temp_store = FILE;")


@asynccontextmanager
async def get_db(db_path: Path) -> AsyncIterator[aiosqlite.Connection]:
    """Open an async SQLite connection with standard pragmas."""
    conn = await aiosqlite.connect(db_path)
    try:
        await configure_connection(conn)
        yield conn
    finally:
        await conn.close()


async def init_db(db_path: Path) -> None:
    """Run ordered schema migrations tracked via PRAGMA user_version."""
    async with get_db(db_path) as conn:
        async with conn.execute("PRAGMA user_version;") as cur:
            row = await cur.fetchone()
            current_version = int(row[0]) if row else 0

        for version, sql in MIGRATIONS:
            if version > current_version:
                await conn.executescript(sql)
                await conn.execute(f"PRAGMA user_version = {version};")
                await conn.commit()
                current_version = version
