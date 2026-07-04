package com.groovecast.backend.portal.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record HeatmapBucket(@JsonProperty("bucket") long positionMs, long count) {}
