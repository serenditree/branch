package io.serenditree.branch.seed.model.filter;

import io.serenditree.branch.seed.model.entities.Seed;
import io.serenditree.branch.seed.model.types.SortingType;
import io.serenditree.root.data.geo.model.LonLatBounds;

public class SeedFilter extends Seed {
    private LonLatBounds bounds = null;
    private SortingType sort = null;
    private int skip = 0;
    private int limit = 10;

    public LonLatBounds getBounds() {
        return bounds;
    }

    public void setBounds(LonLatBounds bounds) {
        this.bounds = bounds;
    }

    public SortingType getSort() {
        return sort;
    }

    public void setSort(SortingType sort) {
        this.sort = sort;
    }

    public int getSkip() {
        return skip;
    }

    public void setSkip(int skip) {
        this.skip = skip;
    }

    public int getLimit() {
        return limit;
    }

    public void setLimit(int limit) {
        this.limit = limit;
    }
}
