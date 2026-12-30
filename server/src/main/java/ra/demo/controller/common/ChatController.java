package ra.demo.controller.common;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import ra.demo.model.dto.request.ChatMessageRequest;
import ra.demo.service.common.ChatService;

import java.security.Principal;

@RestController
@RequiredArgsConstructor
public class ChatController {

    private final ChatService chatService;

    // WebSocket Endpoint: Send message
    @MessageMapping("/chat.sendMessage")
    public void sendMessage(@Payload ChatMessageRequest request, Principal principal) {
        if (principal != null) {
            chatService.sendMessage(principal.getName(), request);
        }
    }

    // REST Endpoints
    @GetMapping("/api/chat/conversations")
    public ResponseEntity<?> getConversations(Authentication authentication) {
        return ResponseEntity.ok(chatService.getUserConversations(authentication.getName()));
    }

    @GetMapping("/api/chat/conversations/{id}/messages")
    public ResponseEntity<?> getMessages(@PathVariable Long id, Authentication authentication) {
        return ResponseEntity.ok(chatService.getConversationMessages(authentication.getName(), id));
    }

    @PutMapping("/api/chat/conversations/{id}/read")
    public ResponseEntity<?> markAsRead(@PathVariable Long id, Authentication authentication) {
        chatService.markAsRead(authentication.getName(), id);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/api/chat/send-invoice")
    public ResponseEntity<?> sendInvoice(@RequestBody ChatMessageRequest request, Authentication authentication) {
        return ResponseEntity.ok(chatService.sendMessage(authentication.getName(), request));
    }

    @PostMapping("/api/chat/conversations/start")
    public ResponseEntity<?> startConversation(@RequestBody ChatMessageRequest request, Authentication authentication) {
        return ResponseEntity.ok(chatService.getOrCreateConversation(authentication.getName(), request.getReceiverId(), request.getRoomId()));
    }

    @DeleteMapping("/api/chat/conversations/{id}")
    public ResponseEntity<?> deleteConversation(@PathVariable Long id, Authentication authentication) {
        chatService.deleteConversation(authentication.getName(), id);
        return ResponseEntity.ok().build();
    }
}
