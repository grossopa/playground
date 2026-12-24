package com.jack.publicform.model;

public record FormSettings(String submitButtonLabel, String successMessage) {

    public static final FormSettings DEFAULT = new FormSettings("提交", "感谢您的提交！");
}
