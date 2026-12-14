package io.serenditree.root.rest.transfer;

import io.serenditree.root.data.generic.model.entities.AbstractEntity;

public class ApiResponse extends AbstractEntity {

    private String message;

    public ApiResponse(String message) {
        this.message = message;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }
}
