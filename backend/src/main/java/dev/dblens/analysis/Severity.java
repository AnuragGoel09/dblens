package dev.dblens.analysis;

/** How urgently a finding deserves attention. Ordered from least to most severe. */
public enum Severity {
    /** Worth knowing; often expected behaviour. */
    INFO,
    /** Likely costing noticeable time or resources. */
    WARNING,
    /** Severe and almost certainly worth fixing. */
    CRITICAL
}
