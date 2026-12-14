package dev.dblens.analysis;

/** How strongly the plan alone supports a finding or recommendation. */
public enum Confidence {
    /** Little evidence; treat as a lead to investigate. */
    LOW,
    /** Supported by the plan, but context DBLens cannot see could change the conclusion. */
    MEDIUM,
    /** Directly observed in the plan. */
    HIGH
}
