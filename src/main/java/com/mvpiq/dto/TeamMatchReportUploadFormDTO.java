package com.mvpiq.dto;

import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.core.MediaType;
import org.jboss.resteasy.annotations.providers.multipart.PartType;

import java.io.File;

public class TeamMatchReportUploadFormDTO {
    @FormParam("file")
    @PartType(MediaType.APPLICATION_OCTET_STREAM)
    public File file;

    @FormParam("contentType")
    @PartType(MediaType.TEXT_PLAIN)
    public String contentType;

    @FormParam("originalFileName")
    @PartType(MediaType.TEXT_PLAIN)
    public String originalFileName;
}