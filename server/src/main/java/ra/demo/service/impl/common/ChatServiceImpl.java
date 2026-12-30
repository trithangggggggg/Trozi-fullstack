package ra.demo.service.impl.common;

import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ra.demo.exception.CustomException;
import ra.demo.model.dto.request.ChatMessageRequest;
import ra.demo.model.dto.response.ChatMessageResponse;
import ra.demo.model.dto.response.ConversationResponse;
import ra.demo.model.entity.ChatMessage;
import ra.demo.model.entity.Conversation;
import ra.demo.model.entity.Invoice;
import ra.demo.model.entity.Room;
import ra.demo.model.entity.User;
import ra.demo.model.enums.MessageType;
import ra.demo.model.enums.UserRole;
import ra.demo.model.enums.UserStatus;
import ra.demo.repository.ChatMessageRepository;
import ra.demo.repository.ConversationRepository;
import ra.demo.repository.InvoiceRepository;
import ra.demo.repository.RoomRepository;
import ra.demo.repository.UserRepository;
import ra.demo.service.common.ChatService;
import ra.demo.service.common.ContactAccessService;
import ra.demo.util.ContactLeakageFilter;
import ra.demo.util.RoomPrivacy;

@Service
@RequiredArgsConstructor
public class ChatServiceImpl implements ChatService {

    private final ConversationRepository conversationRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final UserRepository userRepository;
    private final RoomRepository roomRepository;
    private final InvoiceRepository invoiceRepository;
    private final SimpMessagingTemplate messagingTemplate;
    private final ContactAccessService contactAccess;

    @Override
    @Transactional(readOnly = true)
    public List<ConversationResponse> getUserConversations(String email) {
        Long userId = userRepository.idByEmail(email)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy người dùng."));
        var conversations = conversationRepository.findAllByUserIdOrderByUpdatedAtDesc(userId);
        if (conversations.isEmpty()) return List.of();

        var ids = conversations.stream().map(Conversation::getId).toList();
        var unread = chatMessageRepository.unreadCounts(ids, userId).stream().collect(Collectors.toMap(
                ChatMessageRepository.UnreadCount::getConversationId, ChatMessageRepository.UnreadCount::getUnread));
        var sensitive = conversations.stream().filter(c -> ContactLeakageFilter.containsContact(c.getLastMessage()))
                .map(Conversation::getId).toList();
        var unlocked = contactAccess.unlockedConversationIds(sensitive);
        return conversations.stream()
                .map(c -> mapToConversationResponse(c, userId, unread.getOrDefault(c.getId(), 0L), unlocked.contains(c.getId())))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<ChatMessageResponse> getConversationMessages(String email, Long conversationId) {
        User user = userRepository.findByEmail(email).orElseThrow(() -> CustomException.notFound("Không tìm thấy người dùng."));
        Conversation conversation = conversationRepository.findById(conversationId)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy cuộc trò chuyện."));

        if (!conversation.getTenant().getId().equals(user.getId()) && !conversation.getLandlord().getId().equals(user.getId())) {
            throw CustomException.forbidden("Bạn không có quyền thực hiện thao tác này.");
        }

        boolean unlocked = mayShareContacts(conversation);
        return chatMessageRepository.findByConversationIdOrderByCreatedAtAsc(conversationId).stream()
                .map(message -> mapToChatMessageResponse(message, unlocked))
                .collect(Collectors.toList());
    }

    @Override
    @Transactional
    public ChatMessageResponse sendMessage(String email, ChatMessageRequest request) {
        User sender = userRepository.findByEmail(email).orElseThrow(() -> CustomException.notFound("Không tìm thấy người dùng."));
        if (request.getReceiverId() == null || request.getReceiverId().equals(sender.getId())) {
            throw CustomException.invalid("Vui lòng chọn người nhận khác.");
        }
        User receiver = userRepository.findById(request.getReceiverId()).orElseThrow(() -> CustomException.notFound("Không tìm thấy người nhận."));

        if (sender.getStatus() != UserStatus.ACTIVE || receiver.getStatus() != UserStatus.ACTIVE) {
            throw CustomException.forbidden("Tài khoản trò chuyện không hoạt động.");
        }
        if (request.getConversationId() == null) {
            throw CustomException.invalid("Vui lòng mở cuộc trò chuyện trước khi gửi tin nhắn.");
        }
        Conversation conversation = conversationRepository.findLockedById(request.getConversationId())
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy cuộc trò chuyện."));

        boolean isParticipantPair =
                (conversation.getTenant().getId().equals(sender.getId()) && conversation.getLandlord().getId().equals(receiver.getId())) ||
                (conversation.getLandlord().getId().equals(sender.getId()) && conversation.getTenant().getId().equals(receiver.getId()));
        if (!isParticipantPair) {
            throw CustomException.forbidden("Bạn không có quyền gửi tin nhắn vào cuộc trò chuyện này");
        }

        MessageType messageType = request.getType() != null ? request.getType() : MessageType.TEXT;
        Long invoiceVersion = null;
        String content = request.getContent();
        if (messageType == MessageType.INVOICE) {
            if (request.getAttachmentId() == null) {
                throw CustomException.invalid("Thiếu mã hóa đơn đính kèm");
            }
            // Serialize the check and insert across tabs and devices for this invoice.
            Invoice invoice = invoiceRepository.findLockedById(request.getAttachmentId())
                    .orElseThrow(() -> CustomException.notFound("Không tìm thấy hóa đơn đính kèm"));
            var lease = invoice.getContract();
            if (!lease.getLandlord().getId().equals(sender.getId())
                    || !lease.getTenant().getId().equals(receiver.getId())
                    || conversation.getRoom() == null
                    || !lease.getRoom().getId().equals(conversation.getRoom().getId())) {
                throw CustomException.forbidden("Hóa đơn không thuộc cuộc trò chuyện này.");
            }
            if (!chatMessageRepository.sentInvoiceIds(List.of(invoice.getId())).isEmpty()) {
                throw CustomException.conflict("Hóa đơn này đã được gửi. Bạn có thể xem lại trong tin nhắn.");
            }
            invoiceVersion = invoice.getVersion();
            // Use the same locked snapshot for the attachment version and the amounts.
            var money = java.text.NumberFormat.getIntegerInstance(java.util.Locale.forLanguageTag("vi-VN"));
            content = "Hóa đơn tháng " + invoice.getMonth() + "/" + invoice.getYear() + " · " + lease.getRoom().getRoomName()
                    + "\nĐiện: " + money.format(invoice.getElectricityFee() == null ? 0 : invoice.getElectricityFee())
                    + " đ · Nước: " + money.format(invoice.getWaterFee() == null ? 0 : invoice.getWaterFee())
                    + " đ\nTổng tiền: " + money.format(invoice.getTotalAmount()) + " đ";
        }

        boolean filtered = ContactLeakageFilter.containsContact(content) && !mayShareContacts(conversation);
        if (filtered) content = ContactLeakageFilter.mask(content);
        ChatMessage message = ChatMessage.builder()
                .conversation(conversation)
                .sender(sender)
                .content(content)
                .contactFiltered(filtered)
                .type(messageType)
                .attachmentId(messageType == MessageType.INVOICE ? request.getAttachmentId() : null)
                .invoiceVersion(invoiceVersion)
                .isRead(false)
                .build();
        message = chatMessageRepository.save(message);

        // Update conversation
        conversation.setLastMessage(messageType == MessageType.INVOICE ? "[Hóa đơn]" : content);
        conversation.setDeletedByTenant(false);
        conversation.setDeletedByLandlord(false);

        ChatMessageResponse response = mapToChatMessageResponse(message, true);
        String recipient = receiver.getEmail();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() {
                try {
                    messagingTemplate.convertAndSendToUser(recipient, "/queue/messages", response);
                } catch (RuntimeException ignored) {
                    // The recipient can reload the committed message after reconnecting.
                }
            }
        });
        return response;
    }

    @Override
    @Transactional
    public void markAsRead(String email, Long conversationId) {
        User user = userRepository.findByEmail(email).orElseThrow(() -> CustomException.notFound("Không tìm thấy người dùng."));
        Conversation conversation = conversationRepository.findById(conversationId)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy cuộc trò chuyện"));
        if (!conversation.getTenant().getId().equals(user.getId()) &&
            !conversation.getLandlord().getId().equals(user.getId())) {
            throw CustomException.forbidden("Bạn không có quyền cập nhật cuộc trò chuyện này");
        }
        chatMessageRepository.markMessagesAsRead(conversationId, user.getId());
    }

    @Override
    @Transactional
    public ConversationResponse getOrCreateConversation(String email, Long partnerId, Long roomId) {
        Long userId = userRepository.idByEmail(email)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy người dùng."));
        if (partnerId == null || userId.equals(partnerId)) {
            throw CustomException.invalid("Vui lòng chọn người trò chuyện khác.");
        }

        // A unique constraint on (tenant, landlord, room) permits multiple NULL rooms.
        // Both participants must take the same locks in the same order, including on the first open.
        var people = userRepository.lockParticipants(List.of(userId, partnerId));
        User user = people.stream().filter(u -> userId.equals(u.getId()) && email.equals(u.getEmail())).findFirst()
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy người dùng."));
        User partner = people.stream().filter(u -> partnerId.equals(u.getId())).findFirst()
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy người trò chuyện."));
        if (user.getStatus() != UserStatus.ACTIVE || partner.getStatus() != UserStatus.ACTIVE) {
            throw CustomException.forbidden("Tài khoản trò chuyện không hoạt động.");
        }
        User tenant = user.getRole() == UserRole.LANDLORD ? partner : user;
        User landlord = user.getRole() == UserRole.LANDLORD ? user : partner;

        Room room = null;
        Conversation conversation;
        if (roomId == null) {
            conversation = conversationRepository.generalBetween(userId, partnerId, Pageable.ofSize(1))
                    .stream().findFirst().orElse(null);
        } else {
            room = roomRepository.findById(roomId)
                    .orElseThrow(() -> CustomException.notFound("Không tìm thấy phòng."));
            if (!room.getLandlord().getId().equals(landlord.getId())) {
                throw CustomException.forbidden("Phòng không thuộc chủ trọ trong cuộc trò chuyện này.");
            }
            conversation = conversationRepository.findByTenantAndLandlordAndRoom(tenant.getId(), landlord.getId(), roomId)
                    .orElse(null);
        }
        if (conversation == null) {
            conversation = conversationRepository.save(Conversation.builder()
                    .tenant(tenant).landlord(landlord).room(room).build());
        } else if (userId.equals(conversation.getTenant().getId())) {
            conversation.setDeletedByTenant(false);
        } else {
            conversation.setDeletedByLandlord(false);
        }
        long unread = chatMessageRepository.countUnreadMessages(conversation.getId(), userId);
        boolean unlocked = ContactLeakageFilter.containsContact(conversation.getLastMessage()) && mayShareContacts(conversation);
        return mapToConversationResponse(conversation, userId, unread, unlocked);
    }

    @Override
    @Transactional
    public void deleteConversation(String email, Long conversationId) {
        User user = userRepository.findByEmail(email).orElseThrow(() -> CustomException.notFound("Không tìm thấy người dùng."));
        Conversation conversation = conversationRepository.findLockedById(conversationId)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy cuộc trò chuyện."));

        // Kiểm tra quyền: chỉ tenant hoặc landlord trong conversation mới được xóa
        if (!conversation.getTenant().getId().equals(user.getId()) && !conversation.getLandlord().getId().equals(user.getId())) {
            throw CustomException.forbidden("Bạn không có quyền thực hiện thao tác này.");
        }

        // Soft-delete theo từng phía để không làm mất lịch sử tin nhắn/hóa đơn của đối phương
        if (conversation.getTenant().getId().equals(user.getId())) {
            conversation.setDeletedByTenant(true);
        } else {
            conversation.setDeletedByLandlord(true);
        }

        if (Boolean.TRUE.equals(conversation.getDeletedByTenant()) && Boolean.TRUE.equals(conversation.getDeletedByLandlord())) {
            conversationRepository.delete(conversation);
        } else {
            conversationRepository.save(conversation);
        }
    }

    private boolean mayShareContacts(Conversation c) {
        return contactAccess.canShareInChat(c.getTenant().getId(), c.getLandlord().getId());
    }

    private ConversationResponse mapToConversationResponse(Conversation c, Long currentUserId,
                                                           long unreadCount, boolean unlocked) {
        User partner = c.getTenant().getId().equals(currentUserId) ? c.getLandlord() : c.getTenant();

        return ConversationResponse.builder()
                .id(c.getId())
                .partnerId(partner.getId())
                .partnerName(ContactLeakageFilter.mask(partner.getFullName()))
                .partnerAvatar(partner.getAvatar())
                .partnerRole(partner.getRole().name())
                .roomId(c.getRoom() != null ? c.getRoom().getId() : null)
                .roomName(c.getRoom() != null ? RoomPrivacy.publicText(c.getRoom().getRoomName(), c.getRoom().getAddress()) : null)
                .lastMessage(!unlocked && ContactLeakageFilter.containsContact(c.getLastMessage())
                        ? ContactLeakageFilter.mask(c.getLastMessage()) : c.getLastMessage())
                .updatedAt(c.getUpdatedAt())
                .unreadCount(unreadCount)
                .build();
    }

    private ChatMessageResponse mapToChatMessageResponse(ChatMessage m, boolean unlocked) {
        // Also protect older messages and previews after a deposit has been refunded.
        boolean mask = !unlocked && ContactLeakageFilter.containsContact(m.getContent());
        return ChatMessageResponse.builder()
                .id(m.getId())
                .conversationId(m.getConversation().getId())
                .senderId(m.getSender().getId())
                .senderName(ContactLeakageFilter.mask(m.getSender().getFullName()))
                .senderAvatar(m.getSender().getAvatar())
                .content(mask ? ContactLeakageFilter.mask(m.getContent()) : m.getContent())
                .contactFiltered(mask || Boolean.TRUE.equals(m.getContactFiltered()))
                .type(m.getType())
                .attachmentId(m.getAttachmentId())
                .isRead(m.isRead())
                .createdAt(m.getCreatedAt())
                .build();
    }
}
