package com.eva.evagita.dto;

import com.eva.evagita.model.TaskPriority;
import com.eva.evagita.model.TaskStatus;
import jakarta.validation.constraints.NotBlank;

import java.time.LocalDate;

public class TaskRequest {

    @NotBlank(message = "Task title must not be empty")
    private String title;

    private String description;
    private String descriptionDocument;
    private boolean descriptionDocumentProvided;

    @com.eva.evagita.validation.HttpLink
    private String videoConferenceUrl;

    @com.eva.evagita.validation.HttpLink
    private String fileUrl;

    @com.eva.evagita.validation.HttpLink
    private String locationUrl;

    private TaskStatus status;
    private TaskPriority priority;
    private LocalDate dueDate;
    private Long projectId;
    private Long taskVersion;

    @jakarta.validation.constraints.Size(max=20)
    private java.util.List<@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Email @jakarta.validation.constraints.Size(max=254) String> participantEmails = java.util.List.of();
    public java.util.List<String> getParticipantEmails() { return participantEmails == null ? java.util.List.of() : participantEmails; }
    public void setParticipantEmails(java.util.List<String> emails) { participantEmails = emails; }

    public TaskRequest() {
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getDescriptionDocument() { return descriptionDocument; }
    public void setDescriptionDocument(String value) { descriptionDocument=value; descriptionDocumentProvided=true; }
    public boolean descriptionDocumentProvided() { return descriptionDocumentProvided; }

    public TaskStatus getStatus() {
        return status;
    }

    public void setStatus(TaskStatus status) {
        this.status = status;
    }

    public TaskPriority getPriority() {
        return priority;
    }

    public void setPriority(TaskPriority priority) {
        this.priority = priority;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public void setDueDate(LocalDate dueDate) {
        this.dueDate = dueDate;
    }

    public Long getProjectId() {
        return projectId;
    }

    public void setProjectId(Long projectId) {
        this.projectId = projectId;
    }

    public Long getTaskVersion() {
        return taskVersion;
    }

    public void setTaskVersion(Long taskVersion) {
        this.taskVersion = taskVersion;
    }

    public String getVideoConferenceUrl() { return videoConferenceUrl; }
    public void setVideoConferenceUrl(String value) { this.videoConferenceUrl = value; }

    public String getFileUrl() { return fileUrl; }
    public void setFileUrl(String value) { this.fileUrl = value; }
    public String getLocationUrl() { return locationUrl; }
    public void setLocationUrl(String value) { locationUrl = value; }
}
