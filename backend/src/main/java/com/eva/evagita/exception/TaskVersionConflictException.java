package com.eva.evagita.exception;

public class TaskVersionConflictException extends RuntimeException {

    public TaskVersionConflictException(Long taskId) {
        super("Task " + taskId + " was modified by another request; the task version is stale");
    }
}
