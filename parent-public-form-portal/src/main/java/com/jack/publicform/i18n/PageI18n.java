package com.jack.publicform.i18n;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.jack.publicform.model.FieldType;

import tools.jackson.databind.json.JsonMapper;

@Component
public class PageI18n {

    private static final List<String> JS_KEYS = List.of(
            "requestFailed", "confirmDeleteDraft", "confirmPublish", "confirmClose", "confirmCloseSimple",
            "confirmDeleteField", "confirmDeleteBlock", "confirmDeleteSection",
            "deleteField", "deleteSubheading", "deleteSection", "deleteDivider", "deleteImage",
            "layoutKindField", "layoutKindSubheading", "layoutKindDivider", "layoutKindSection", "layoutKindImage",
            "unnamed", "unnamedField", "unnamedSubheading", "unnamedSection", "unnamedImage",
            "widthFull", "widthHalf", "widthThird", "childCount",
            "defaultSubheading", "defaultSection",
            "previewTitlePlaceholder", "previewSubheadingPlaceholder", "previewSectionTitlePlaceholder",
            "previewSectionEmpty", "previewImagePlaceholder", "selectPlaceholder",
            "imageEmpty", "imageLoaded", "imageUploading", "imageUploaded", "imageTypeInvalid", "imageTooLarge",
            "required", "requiredHintOff",
            "consentAlwaysRequired", "fieldCount", "defaultOption1", "defaultOption2",
            "minNumberLabel", "maxNumberLabel", "minNumberPlaceholder", "maxNumberPlaceholder",
            "minDateLabel", "maxDateLabel", "headingEdit", "headingNew", "subCurrentVersion",
            "subDraftSuffix", "subNew", "slugLocked", "slugHint", "slugPlaceholderNew", "saved",
            "defaultSubmitLabel", "defaultSuccessMessage",
            "status.published", "status.draft", "status.closed");

    private final Messages messages;
    private final JsonMapper jsonMapper;

    public PageI18n(Messages messages, JsonMapper jsonMapper) {
        this.messages = messages;
        this.jsonMapper = jsonMapper;
    }

    public String toJson(Locale locale) {
        Map<String, String> values = new LinkedHashMap<>();
        for (String key : JS_KEYS) {
            values.put(key, messages.get(locale, "js." + key));
        }
        for (FieldType type : FieldType.values()) {
            values.put("fieldType." + type.name(), messages.get(locale, "fieldType." + type.name()));
        }
        return jsonMapper.writeValueAsString(values);
    }
}
