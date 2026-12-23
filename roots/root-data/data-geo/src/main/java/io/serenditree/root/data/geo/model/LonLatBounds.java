package io.serenditree.root.data.geo.model;

import io.serenditree.root.data.generic.model.entities.AbstractEntity;
import jakarta.json.bind.annotation.JsonbCreator;
import jakarta.json.bind.annotation.JsonbProperty;
import jakarta.json.bind.annotation.JsonbTransient;

/**
 * Represents a bounding box by its south-western and north-eastern corners.
 */
public class LonLatBounds extends AbstractEntity {

    private static final String FIELD_SOUTH_WEST = "southWest";
    private static final String FIELD_NORTH_EAST = "northEast";

    private LonLat southWest;

    private LonLat northEast;

    @JsonbCreator
    public LonLatBounds(
        @JsonbProperty(FIELD_SOUTH_WEST) LonLat southWest,
        @JsonbProperty(FIELD_NORTH_EAST) LonLat northEast
    ) {
        this.southWest = southWest;
        this.northEast = northEast;
    }

    /**
     * Convenience method for getting the southernmost or bottom bounding - the latitude of southWest.
     *
     * @return The latitude of southWest.
     */
    @JsonbTransient
    public Double getSouth() {
        return this.southWest.getLat();
    }

    /**
     * Convenience method for getting the westernmost or left bounding - the longitude of southWest.
     *
     * @return The longitude of southWest.
     */
    @JsonbTransient
    public Double getWest() {
        return this.southWest.getLon();
    }

    /**
     * Convenience method for getting the northernmost or top bounding - the latitude of northEast.
     *
     * @return The latitude of northEast.
     */
    @JsonbTransient
    public Double getNorth() {
        return this.northEast.getLat();
    }

    /**
     * Convenience method for getting the easternmost or right bounding - the longitude of northEast.
     *
     * @return The longitude of northEast.
     */
    @JsonbTransient
    public Double getEast() {
        return this.northEast.getLon();
    }

    public LonLat getSouthWest() {
        return southWest;
    }

    public void setSouthWest(LonLat southWest) {
        this.southWest = southWest;
    }

    public LonLat getNorthEast() {
        return northEast;
    }

    public void setNorthEast(LonLat northEast) {
        this.northEast = northEast;
    }
}
