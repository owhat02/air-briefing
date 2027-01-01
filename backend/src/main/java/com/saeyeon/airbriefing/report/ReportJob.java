package com.saeyeon.airbriefing.report;

import tools.jackson.databind.JsonNode;

import java.util.UUID;

public record ReportJob(UUID jobId, long snapshotId, String status, String reasonCode, JsonNode report) {
}
