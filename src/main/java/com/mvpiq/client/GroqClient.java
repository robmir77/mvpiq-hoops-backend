package com.mvpiq.client;

import com.mvpiq.dto.ai.GroqChatCompletionRequestDTO;
import com.mvpiq.dto.ai.GroqChatCompletionResponseDTO;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

@Path("/chat/completions")
@RegisterRestClient(configKey = "groq-api")
@ApplicationScoped
public interface GroqClient {
    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    GroqChatCompletionResponseDTO createChatCompletion(
            @HeaderParam("Authorization") String authorization,
            GroqChatCompletionRequestDTO request);
}
