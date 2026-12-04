package com.hwservice.copilot.domain;

/** A form value that differs from the selected order product (AC-10): field, entered value, order value. */
public record FieldWarning(String field, String entered, String order) {
}
