package ra.demo.repository;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ra.demo.model.entity.ChatMessage;

import java.util.List;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {

    @Query("""
        select distinct i.id from Invoice i, ChatMessage m
        where i.id in :ids and m.type = ra.demo.model.enums.MessageType.INVOICE
        and m.attachmentId = i.id and (m.invoiceVersion is null or m.invoiceVersion = i.version)
        and m.sender.id = i.contract.landlord.id
        and m.conversation.tenant.id = i.contract.tenant.id
        and m.conversation.room.id = i.contract.room.id
        """)
    java.util.Set<Long> sentInvoiceIds(@Param("ids") List<Long> ids);

    @EntityGraph(attributePaths = "sender")
    @Query("select m from ChatMessage m where m.conversation.id = :id order by m.createdAt, m.id")
    List<ChatMessage> findByConversationIdOrderByCreatedAtAsc(@Param("id") Long conversationId);

    interface UnreadCount {
        Long getConversationId();
        long getUnread();
    }

    @Query("""
        select m.conversation.id as conversationId, count(m) as unread from ChatMessage m
        where m.conversation.id in :ids and m.sender.id <> :userId and m.isRead = false
        group by m.conversation.id
        """)
    List<UnreadCount> unreadCounts(@Param("ids") List<Long> ids, @Param("userId") Long userId);

    @Modifying
    @Query("UPDATE ChatMessage m SET m.isRead = true WHERE m.conversation.id = :conversationId AND m.sender.id != :userId AND m.isRead = false")
    void markMessagesAsRead(@Param("conversationId") Long conversationId, @Param("userId") Long userId);
    
    @Query("SELECT COUNT(m) FROM ChatMessage m WHERE m.conversation.id = :conversationId AND m.sender.id != :userId AND m.isRead = false")
    long countUnreadMessages(@Param("conversationId") Long conversationId, @Param("userId") Long userId);
}
