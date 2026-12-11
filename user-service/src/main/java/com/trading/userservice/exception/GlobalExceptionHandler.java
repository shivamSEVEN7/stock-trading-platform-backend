package com.trading.userservice.exception;

import com.trading.userservice.dto.ApiResponse;
import com.trading.userservice.dto.ErrorDetails;
import jakarta.persistence.EntityNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;

@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    // ==================== AUTHENTICATION EXCEPTIONS ====================

    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ApiResponse<Void>> handleBadCredentials(BadCredentialsException ex, HttpServletRequest request) {
        log.warn("Bad credentials for path: {}", request.getRequestURI());
        return buildErrorResponse(HttpStatus.UNAUTHORIZED, "Invalid credentials", "INVALID_CREDENTIALS", request.getRequestURI());
    }

    @ExceptionHandler(UsernameNotFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleUsernameNotFound(UsernameNotFoundException ex, HttpServletRequest request) {
        log.warn("User not found for path: {}", request.getRequestURI());
        // Generic message to prevent user enumeration
        return buildErrorResponse(HttpStatus.UNAUTHORIZED, "Invalid credentials", "INVALID_CREDENTIALS", request.getRequestURI());
    }

    @ExceptionHandler(RefreshTokenRotationException.class)
    public ResponseEntity<ApiResponse<Void>> handleRefreshTokenRotation(RefreshTokenRotationException ex, HttpServletRequest request) {
        log.warn("Refresh token rotation failed: {}", ex.getMessage());
        return buildErrorResponse(HttpStatus.UNAUTHORIZED, ex.getMessage(), "INVALID_TOKEN", request.getRequestURI());
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Void>> handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
        log.warn("Access denied for path: {}", request.getRequestURI());
        return buildErrorResponse(HttpStatus.FORBIDDEN, "Access denied", "ACCESS_DENIED", request.getRequestURI());
    }

    // ==================== VALIDATION EXCEPTIONS ====================

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidationErrors(MethodArgumentNotValidException ex, HttpServletRequest request) {
        Map<String, String> fieldErrors = ex.getBindingResult().getFieldErrors().stream()
                .collect(Collectors.toMap(
                        fieldError -> fieldError.getField(),
                        fieldError -> fieldError.getDefaultMessage() != null ? fieldError.getDefaultMessage() : "Invalid value",
                        (existing, replacement) -> existing
                ));

        log.warn("Validation failed for {}: {}", request.getRequestURI(), fieldErrors);
        ErrorDetails error = new ErrorDetails(HttpStatus.BAD_REQUEST.value(), "VALIDATION_FAILED", request.getRequestURI(), fieldErrors);
        return ResponseEntity.badRequest()
                .body(ApiResponse.failure("Validation failed", error));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleConstraintViolation(ConstraintViolationException ex, HttpServletRequest request) {
        Map<String, String> fieldErrors = ex.getConstraintViolations().stream()
                .collect(Collectors.toMap(
                        violation -> extractFieldName(violation),
                        ConstraintViolation::getMessage,
                        (existing, replacement) -> existing
                ));

        log.warn("Constraint violation for {}: {}", request.getRequestURI(), fieldErrors);
        ErrorDetails error = new ErrorDetails(HttpStatus.BAD_REQUEST.value(), "VALIDATION_FAILED", request.getRequestURI(), fieldErrors);
        return ResponseEntity.badRequest()
                .body(ApiResponse.failure("Validation failed", error));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiResponse<Void>> handleIllegalArgument(IllegalArgumentException ex, HttpServletRequest request) {
        log.warn("Invalid argument for {}: {}", request.getRequestURI(), ex.getMessage());
        return buildErrorResponse(HttpStatus.BAD_REQUEST, ex.getMessage(), "INVALID_INPUT", request.getRequestURI());
    }

    // ==================== CONFLICT / DATA INTEGRITY EXCEPTIONS ====================

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleDataIntegrityViolation(DataIntegrityViolationException ex, HttpServletRequest request) {
        String causeMsg = ex.getMostSpecificCause() != null
                ? ex.getMostSpecificCause().getMessage()
                : ex.getMessage();
        log.warn("Data integrity violation for {}: {}", request.getRequestURI(), causeMsg);

        String message = "Resource already exists";
        String code = "DUPLICATE_RESOURCE";

        String causeMessage = causeMsg != null ? causeMsg.toLowerCase() : "";

        if (causeMessage.contains("username")) {
            message = "Username already taken";
            code = "USERNAME_TAKEN";
        } else if (causeMessage.contains("email")) {
            message = "Email already registered";
            code = "EMAIL_TAKEN";
        } else if (causeMessage.contains("phone")) {
            message = "Phone number already registered";
            code = "PHONE_TAKEN";
        }

        return buildErrorResponse(HttpStatus.CONFLICT, message, code, request.getRequestURI());
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiResponse<Void>> handleResponseStatusException(ResponseStatusException ex, HttpServletRequest request) {
        HttpStatus status = HttpStatus.valueOf(ex.getStatusCode().value());
        String message = ex.getReason() != null ? ex.getReason() : status.getReasonPhrase();

        // Map common status codes to error codes
        String code;
        switch (status) {
            case CONFLICT -> code = "DUPLICATE_RESOURCE";
            case BAD_REQUEST -> code = "INVALID_INPUT";
            case UNAUTHORIZED -> code = "INVALID_CREDENTIALS";
            case FORBIDDEN -> code = "ACCESS_DENIED";
            case NOT_FOUND -> code = "NOT_FOUND";
            default -> code = "ERROR";
        }

        log.warn("ResponseStatusException for {}: {} - {}", request.getRequestURI(), status, message);
        return buildErrorResponse(status, message, code, request.getRequestURI());
    }

    // ==================== NOT FOUND EXCEPTIONS ====================

    @ExceptionHandler(EntityNotFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleEntityNotFound(EntityNotFoundException ex, HttpServletRequest request) {
        log.warn("Entity not found for {}: {}", request.getRequestURI(), ex.getMessage());
        return buildErrorResponse(HttpStatus.NOT_FOUND, "Resource not found", "NOT_FOUND", request.getRequestURI());
    }

    // ==================== GENERIC EXCEPTION HANDLER ====================

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleGeneric(Exception ex, HttpServletRequest request) {
        log.error("Unexpected error for path: {}", request.getRequestURI(), ex);
        return buildErrorResponse(HttpStatus.INTERNAL_SERVER_ERROR, "Internal server error", "INTERNAL_ERROR", request.getRequestURI());
    }

    // ==================== HELPER METHODS ====================

    private ResponseEntity<ApiResponse<Void>> buildErrorResponse(HttpStatus status, String message, String code, String path) {
        ErrorDetails error = new ErrorDetails(status.value(), code, path, null);
        return ResponseEntity.status(status)
                .body(ApiResponse.failure(message, error));
    }

    private String extractFieldName(ConstraintViolation<?> violation) {
        // Extract field name from property path (e.g., "username" from "registerRequest.username")
        String path = violation.getPropertyPath().toString();
        int lastDot = path.lastIndexOf('.');
        return lastDot >= 0 ? path.substring(lastDot + 1) : path;
    }
}