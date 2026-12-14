package dev.dblens.plan.model;

/**
 * Buffer usage for one node (or for planning), present only when captured with {@code BUFFERS}.
 * Counts are in blocks (8 KiB by default) and, like PostgreSQL itself, <em>include all child
 * nodes</em>. Each field is {@code null} when absent from the input.
 */
public record Buffers(
        Long sharedHit,
        Long sharedRead,
        Long sharedDirtied,
        Long sharedWritten,
        Long localHit,
        Long localRead,
        Long localDirtied,
        Long localWritten,
        Long tempRead,
        Long tempWritten) {

    public boolean hasNoValues() {
        return sharedHit == null && sharedRead == null && sharedDirtied == null && sharedWritten == null
                && localHit == null && localRead == null && localDirtied == null && localWritten == null
                && tempRead == null && tempWritten == null;
    }

    /** True if the node read or wrote temporary files (spilled to disk). */
    public boolean usedTempFiles() {
        return (tempRead != null && tempRead > 0) || (tempWritten != null && tempWritten > 0);
    }
}
