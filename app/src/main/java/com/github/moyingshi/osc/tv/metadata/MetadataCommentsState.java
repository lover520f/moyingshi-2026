package com.github.moyingshi.osc.tv.metadata;

import com.github.moyingshi.osc.tv.metadata.MetadataComments.Entry;
import com.github.moyingshi.osc.tv.metadata.MetadataComments.Kind;

import java.util.List;

public record MetadataCommentsState(boolean available, Tab shortComments, Tab reviews) {
    public enum Status { IDLE, LOADING, READY, DISABLED, NO_MATCH, EMPTY, FILTERED, ERROR, RATE_LIMITED, UNAVAILABLE }

    public record Tab(List<Entry> entries, Status status, boolean hasMore) {
        public Tab { entries = List.copyOf(entries); }

        public boolean canRetry() {
            return status == Status.ERROR || status == Status.RATE_LIMITED || status == Status.UNAVAILABLE;
        }
    }

    private static final Tab DISABLED = new Tab(List.of(), Status.DISABLED, false);
    public static final MetadataCommentsState INACTIVE = new MetadataCommentsState(false, DISABLED, DISABLED);

    public Tab tab(Kind kind) { return kind == Kind.REVIEW ? reviews : shortComments; }
}
