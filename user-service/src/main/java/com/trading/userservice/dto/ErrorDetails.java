package com.trading.userservice.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Map;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorDetails(
        int status,
        String code,                       // e.g. "VALIDATION_FAILED", "USERNAME_TAKEN"
        String path,
        Map<String, String> fieldErrors    // only for validation errors
) {}