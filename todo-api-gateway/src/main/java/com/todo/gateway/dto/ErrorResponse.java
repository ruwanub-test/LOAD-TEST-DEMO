package com.todo.gateway.dto;

/** An error the gateway itself returns (before or instead of calling the todo app). */
public record ErrorResponse(int code, String message) {
}
