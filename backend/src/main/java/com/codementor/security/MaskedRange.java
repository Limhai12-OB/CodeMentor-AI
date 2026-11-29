package com.codementor.security;

/**
 * A secret value inside an otherwise normal file. Lines are 1-based, columns 0-based, end exclusive
 * (UTF-16 code units of the decoded line). Never contains the secret itself.
 */
public record MaskedRange(int line, int startCol, int endCol, String rule) {}
