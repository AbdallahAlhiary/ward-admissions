package io.github.abdallahalhiary.wardadmissions.audit.application;

import java.util.List;

public record AuditPage(List<AuditEntry> items, int page, int size, long total) {}
