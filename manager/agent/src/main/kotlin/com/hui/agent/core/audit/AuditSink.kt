package com.hui.agent.core.audit

/** Audit events are append-only JSONL. Sensitive values are already redacted by callers. */
interface AuditSink {
    fun audit(type: String, fields: Map<String, Any?> = emptyMap())
    fun event(type: String, fields: Map<String, Any?> = emptyMap()) {}
}
