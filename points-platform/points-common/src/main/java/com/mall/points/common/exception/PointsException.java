package com.mall.points.common.exception;

import com.mall.points.common.enums.ErrorCode;
import lombok.Getter;

@Getter
public class PointsException extends RuntimeException {

    private final int code;
    private final String errorMessage;

    public PointsException(ErrorCode errorCode) {
        super(errorCode.getMessage());
        this.code = errorCode.getCode();
        this.errorMessage = errorCode.getMessage();
    }

    public PointsException(ErrorCode errorCode, String detail) {
        super(errorCode.getMessage() + ": " + detail);
        this.code = errorCode.getCode();
        this.errorMessage = errorCode.getMessage() + ": " + detail;
    }

    public PointsException(int code, String message) {
        super(message);
        this.code = code;
        this.errorMessage = message;
    }
}
