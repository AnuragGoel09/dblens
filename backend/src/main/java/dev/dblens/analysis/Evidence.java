package dev.dblens.analysis;

/**
 * One observed value from the plan that supports a finding.
 *
 * @param nodeId the plan node it comes from, or null for statement-level values
 * @param label  human-readable name, e.g. "Rows removed by filter"
 * @param value  the value as found in, or computed from, the plan (number or text)
 */
public record Evidence(String nodeId, String label, Object value) {}
