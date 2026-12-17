package com.firefly.tv.ui.activity;

public final class FlagBrowseState {

    private int committed;
    private int focus;
    private int commitRevision;

    public FlagBrowseState() {
        this(-1, -1, 0);
    }

    private FlagBrowseState(int committed, int focus, int revision) {
        this.committed = committed;
        this.focus = focus;
        this.commitRevision = revision;
    }

    public void reset(int committed, int count) {
        this.committed = valid(committed, count) ? committed : -1;
        this.focus = this.committed;
    }

    public boolean browse(int position, int count) {
        if (!valid(position, count)) return false;
        focus = position;
        return true;
    }

    public ConfirmResult confirm(int count) {
        if (!valid(focus, count) || focus == committed) return new ConfirmResult(committed, false, commitRevision);
        committed = focus;
        commitRevision++;
        return new ConfirmResult(committed, true, commitRevision);
    }

    public int getCommitted() {
        return committed;
    }

    public int getFocus() {
        return focus;
    }

    public int getCommitRevision() {
        return commitRevision;
    }

    private static boolean valid(int position, int count) {
        return position >= 0 && position < count;
    }

    public record ConfirmResult(int committed, boolean changed, int revision) {
    }
}
