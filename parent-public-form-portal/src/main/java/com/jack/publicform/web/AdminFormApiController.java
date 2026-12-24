package com.jack.publicform.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.jack.publicform.form.FormRequest;
import com.jack.publicform.model.FormDefinition;
import com.jack.publicform.security.ClientInfo;
import com.jack.publicform.security.IpHasher;
import com.jack.publicform.service.FormService;

import jakarta.servlet.http.HttpServletRequest;

@RestController
@RequestMapping(path = "/api/admin/forms", produces = MediaType.APPLICATION_JSON_VALUE)
public class AdminFormApiController {

    public record FormApiResponse(String id, String slug, String status, int version) {
    }

    private final FormService forms;
    private final IpHasher ipHasher;

    public AdminFormApiController(FormService forms, IpHasher ipHasher) {
        this.forms = forms;
        this.ipHasher = ipHasher;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<FormApiResponse> create(@RequestBody FormRequest request,
                                                  Authentication authentication, HttpServletRequest http) {
        FormDefinition form = forms.create(request, authentication.getName(), ip(http));
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(form));
    }

    @PutMapping(path = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public FormApiResponse update(@PathVariable String id, @RequestBody FormRequest request,
                                  Authentication authentication, HttpServletRequest http) {
        return toResponse(forms.update(id, request, authentication.getName(), ip(http)));
    }

    @PostMapping("/{id}/publish")
    public FormApiResponse publish(@PathVariable String id, Authentication authentication,
                                   HttpServletRequest http) {
        return toResponse(forms.publish(id, authentication.getName(), ip(http)));
    }

    @PostMapping("/{id}/close")
    public FormApiResponse close(@PathVariable String id, Authentication authentication,
                                 HttpServletRequest http) {
        return toResponse(forms.close(id, authentication.getName(), ip(http)));
    }

    @PostMapping("/{id}/reopen")
    public FormApiResponse reopen(@PathVariable String id, Authentication authentication,
                                  HttpServletRequest http) {
        return toResponse(forms.reopen(id, authentication.getName(), ip(http)));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id, Authentication authentication,
                                       HttpServletRequest http) {
        forms.delete(id, authentication.getName(), ip(http));
        return ResponseEntity.noContent().build();
    }

    private String ip(HttpServletRequest http) {
        return ipHasher.hash(ClientInfo.ip(http));
    }

    private static FormApiResponse toResponse(FormDefinition form) {
        return new FormApiResponse(form.id(), form.slug(), form.status().name(), form.version());
    }
}
