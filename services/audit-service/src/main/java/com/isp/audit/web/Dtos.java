package com.isp.audit.web;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class Dtos {
    private Dtos() { }

    /** One audit line. before / after / metadata are only filled in the detail view. */
    public record RecordDto(long seq, UUID id, Instant occurredAt, String service, String module, String action,
                            String entityType, String entityId, String entityLabel, String outcome,
                            String sensitivity, String actorUserId, String actorName, UUID branchId,
                            String ipAddress, String correlationId, UUID causedBy, String reason, String summary,
                            JsonNode before, JsonNode after, JsonNode metadata, String hash, String prevHash) { }

    public record PageDto<T>(List<T> content, int number, int size, long totalElements, int totalPages) { }

    public record MetaDto(List<String> modules, List<String> actions, List<String> outcomes, List<String> sensitivities) { }

    public record RelatedDto(RecordDto record, List<RecordDto> related) { }
}
