package com.eva.evagita.service;

import com.eva.evagita.model.Task;

public final class OverdueCycleKey {

    private OverdueCycleKey() {
    }

    public static String forTask(Task task) {
        return "task:" + task.getId()
                + ":due:" + task.getDueDate()
                + ":version:" + task.getOverdueCycleVersion();
    }
}
