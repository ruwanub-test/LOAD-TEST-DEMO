package com.saberion.app.todo;

import java.util.List;

import com.saberion.app.todo.request.TodoRequest;
import com.saberion.app.todo.request.TodoUpdateRequest;
import com.saberion.app.todo.response.TodoResponse;

public interface TodoService {

    String createTodo(TodoRequest request, String userId);

    void updateTodo(TodoUpdateRequest request, String todoId, String userId);

    TodoResponse findTodoById(String todoId);

    List<TodoResponse> findAllTodosForToday(String userId);

    List<TodoResponse> findAllTodosByCategory(String catId, String userId);

    List<TodoResponse> findAllDueTodos(String userId);

    void deleteTodoById(String todoId);
}
