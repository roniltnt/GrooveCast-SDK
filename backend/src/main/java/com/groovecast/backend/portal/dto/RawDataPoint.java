package com.groovecast.backend.portal.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record RawDataPoint(long positionMs, long listenerCount) {}
