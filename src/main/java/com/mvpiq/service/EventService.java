package com.mvpiq.service;

import com.mvpiq.dto.EventDTO;
import com.mvpiq.dto.EventLocationDTO;
import com.mvpiq.dto.EventParticipantDTO;
import com.mvpiq.model.Event;
import com.mvpiq.model.EventLocation;
import com.mvpiq.model.EventParticipant;
import com.mvpiq.model.User;
import com.mvpiq.model.Conversation;
import com.mvpiq.model.ConversationParticipant;
import com.mvpiq.model.Message;
import com.mvpiq.enums.NotificationType;
import com.mvpiq.repositories.ConversationRepository;
import com.mvpiq.repositories.ConversationParticipantRepository;
import com.mvpiq.repositories.MessageRepository;
import com.mvpiq.service.notification.NotificationService;
import com.mvpiq.repositories.EventLocationRepository;
import com.mvpiq.repositories.EventParticipantRepository;
import com.mvpiq.repositories.EventRepository;
import com.mvpiq.repositories.UserRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.NotFoundException;
import lombok.extern.slf4j.Slf4j;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@ApplicationScoped
@Transactional
public class EventService {

    @Inject
    EventRepository eventRepository;

    @Inject
    EventParticipantRepository participantRepository;

    @Inject
    EventLocationRepository locationRepository;

    @Inject
    UserRepository userRepository;

    @Inject
    EntityManager em;

    @Inject
    ConversationRepository conversationRepository;

    @Inject
    ConversationParticipantRepository conversationParticipantRepository;

    @Inject
    MessageRepository messageRepository;

    @Inject
    NotificationService notificationService;

    // ─────────────────────────────────────────────────────────────────────────
    // CRUD EVENTI
    // ─────────────────────────────────────────────────────────────────────────

    /** Restituisce la lista degli eventi pubblici prossimi, filtrabili per tipo. */
    public List<EventDTO> getUpcomingEvents(String type) {
        return eventRepository.findUpcoming(type)
                .stream()
                .map(this::toDTO)
                .collect(Collectors.toList());
    }

    /** Restituisce il dettaglio di un evento con i partecipanti. */
    public EventDTO getById(UUID eventId, UUID requesterId) {
        Event event = eventRepository.findByIdWithParticipants(eventId)
                .orElseThrow(NotFoundException::new);
        boolean isPublic = "PUBLIC".equals(event.getVisibility());
        boolean isCreator = requesterId != null && event.getCreator().getId().equals(requesterId);
        boolean isParticipant = requesterId != null
                && participantRepository.existsByEventAndUser(eventId, requesterId);
        if (!isPublic && !isCreator && !isParticipant) throw new NotFoundException();
        return toDTOWithParticipants(event);
    }

    /** Restituisce gli eventi creati da un utente. */
    public List<EventDTO> getByCreator(UUID creatorId) {
        return eventRepository.findByCreator(creatorId)
                .stream()
                .map(this::toDTO)
                .collect(Collectors.toList());
    }

    /** Restituisce gli eventi a cui un utente partecipa. */
    public List<EventDTO> getByParticipant(UUID userId) {
        return eventRepository.findByParticipant(userId)
                .stream()
                .map(this::toDTO)
                .collect(Collectors.toList());
    }

    /** Crea un nuovo evento. */
    public EventDTO create(UUID creatorId, EventDTO dto) {
        log.info("Creating event '{}' by user {}", dto.getTitle(), creatorId);

        User creator = userRepository.findById(creatorId);
        if (creator == null) throw new NotFoundException("Creator not found");

        Event event = new Event();
        event.setCreator(creator);
        event.setType(dto.getType());
        event.setTitle(dto.getTitle());
        event.setDescription(dto.getDescription());
        event.setStartsAt(dto.getStartsAt());
        event.setEndsAt(dto.getEndsAt());
        if (dto.getStartsAt() == null || !dto.getStartsAt().isAfter(OffsetDateTime.now())) {
            throw new BadRequestException("Event start must be in the future");
        }
        if (dto.getEndsAt() != null && !dto.getEndsAt().isAfter(dto.getStartsAt())) {
            throw new BadRequestException("Event end must be after event start");
        }
        if (dto.getEndsAt() != null && dto.getStartsAt() != null && !dto.getEndsAt().isAfter(dto.getStartsAt())) {
            throw new BadRequestException("Event end must be after event start");
        }
        if (dto.getMaxParticipants() != null && dto.getMaxParticipants() < 1) {
            throw new BadRequestException("Maximum participants must be positive");
        }
        if (dto.getEntryFeeAmount() != null && dto.getEntryFeeAmount().signum() < 0) {
            throw new BadRequestException("Entry fee cannot be negative");
        }
        event.setMaxParticipants(dto.getMaxParticipants());
        event.setEntryFeeAmount(dto.getEntryFeeAmount());
        event.setEntryFeeCurrency(dto.getEntryFeeCurrency() != null ? dto.getEntryFeeCurrency() : "EUR");
        event.setPrizeDescription(dto.getPrizeDescription());
        event.setAllowWaitlist(dto.getAllowWaitlist() == null || dto.getAllowWaitlist());
        event.setStatus(dto.getStatus() != null ? dto.getStatus() : "OPEN");
        event.setVisibility(dto.getVisibility() != null ? dto.getVisibility() : "PUBLIC");
        event.setTags(dto.getTags());
        event.setCreatedAt(OffsetDateTime.now());
        event.setUpdatedAt(OffsetDateTime.now());

        if (dto.getLocationId() != null) {
            EventLocation loc = locationRepository.findById(dto.getLocationId());
            if (loc == null) throw new NotFoundException("Location not found");
            event.setLocation(loc);
        }

        Conversation chat = new Conversation();
        chat.setTitle("Evento: " + event.getTitle());
        chat.setCreatedAt(OffsetDateTime.now());
        conversationRepository.persist(chat);
        event.setConversation(chat);
        eventRepository.persist(event);

        // Il creatore viene aggiunto automaticamente come partecipante e membro della chat evento.
        addParticipantInternal(event, creator, "GOING");
        addChatParticipant(chat, creator);
        recalculateStatus(event);

        log.info("Event created with id {}", event.getId());
        return toDTO(event);
    }

    /** Aggiorna un evento esistente. Solo il creatore può modificarlo. */
    public EventDTO update(UUID creatorId, UUID eventId, EventDTO dto) {
        Event event = eventRepository.findActiveById(eventId)
                .orElseThrow(NotFoundException::new);

        if (!event.getCreator().getId().equals(creatorId)) {
            throw new ForbiddenException("Only the creator can update this event");
        }

        event.setTitle(dto.getTitle());
        event.setDescription(dto.getDescription());
        event.setStartsAt(dto.getStartsAt());
        event.setEndsAt(dto.getEndsAt());
        if (dto.getStartsAt() != null && !dto.getStartsAt().isAfter(OffsetDateTime.now())) {
            throw new BadRequestException("Event start must be in the future");
        }
        if (dto.getMaxParticipants() != null && dto.getMaxParticipants() < 1) {
            throw new BadRequestException("Maximum participants must be positive");
        }
        if (dto.getEntryFeeAmount() != null && dto.getEntryFeeAmount().signum() < 0) {
            throw new BadRequestException("Entry fee cannot be negative");
        }
        event.setMaxParticipants(dto.getMaxParticipants());
        event.setEntryFeeAmount(dto.getEntryFeeAmount());
        if (dto.getEntryFeeCurrency() != null) event.setEntryFeeCurrency(dto.getEntryFeeCurrency());
        event.setPrizeDescription(dto.getPrizeDescription());
        if (dto.getAllowWaitlist() != null) event.setAllowWaitlist(dto.getAllowWaitlist());
        event.setVisibility(dto.getVisibility());
        event.setTags(dto.getTags());
        event.setUpdatedAt(OffsetDateTime.now());

        if (dto.getStatus() != null) {
            event.setStatus(dto.getStatus());
        }

        if (dto.getLocationId() != null) {
            EventLocation loc = locationRepository.findById(dto.getLocationId());
            if (loc == null) throw new NotFoundException("Location not found");
            event.setLocation(loc);
        }

        if (event.getConversation() != null) {
            event.getConversation().setTitle("Evento: " + event.getTitle());
        }
        promoteWaitlist(event);
        recalculateStatus(event);
        return toDTO(event);
    }

    /**
     * Soft-delete di un evento. Solo il creatore può eliminarlo.
     * Non elimina fisicamente: imposta deletedAt.
     */
    public void delete(UUID creatorId, UUID eventId) {
        Event event = eventRepository.findActiveById(eventId)
                .orElseThrow(NotFoundException::new);

        if (!event.getCreator().getId().equals(creatorId)) {
            throw new ForbiddenException("Only the creator can delete this event");
        }

        for (EventParticipant p : participantRepository.findByEvent(eventId)) {
            if (!p.getUser().getId().equals(creatorId)) {
                notificationService.createNotification(p.getUser().getId(), "Evento annullato",
                        "L'evento \"" + event.getTitle() + "\" è stato annullato.",
                        NotificationType.EVENT_CANCELLED, Map.of("type", "EVENT_CANCELLED", "eventId", eventId.toString(), "action", "OPEN_EVENT"));
            }
        }
        event.setDeletedAt(OffsetDateTime.now());
        event.setStatus("CANCELLED");
        event.setUpdatedAt(OffsetDateTime.now());
        log.info("Event {} soft-deleted by {}", eventId, creatorId);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // PARTECIPAZIONI / RSVP
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Un utente si iscrive autonomamente a un evento (GOING).
     * Controlla che l'evento non sia pieno e che l'utente non sia già iscritto.
     */
    public EventParticipantDTO join(UUID userId, UUID eventId) {
        Event event = eventRepository.findActiveById(eventId).orElseThrow(NotFoundException::new);
        em.lock(event, LockModeType.PESSIMISTIC_WRITE);
        if (!List.of("OPEN", "FULL").contains(event.getStatus())
                || !event.getStartsAt().isAfter(OffsetDateTime.now())) {
            throw new BadRequestException("Event is not open for registration");
        }
        if (participantRepository.existsByEventAndUser(eventId, userId)) {
            throw new BadRequestException("User is already registered for this event");
        }
        User user = userRepository.findById(userId);
        if (user == null) throw new NotFoundException("User not found");
        boolean full = event.getMaxParticipants() != null
                && participantRepository.countGoingByEvent(eventId) >= event.getMaxParticipants();
        if (full && !Boolean.TRUE.equals(event.getAllowWaitlist())) {
            throw new BadRequestException("Event is full and the waitlist is disabled");
        }
        EventParticipant participant = addParticipantInternal(event, user, full ? "WAITLISTED" : "GOING");
        if (event.getConversation() != null) addChatParticipant(event.getConversation(), user);
        if (full) {
            sendEventChatMessage(event, user, user.getDisplayName() + " si è aggiunto alla lista d'attesa.");
        } else {
            sendEventChatMessage(event, user, user.getDisplayName() + " si è iscritto all'evento.");
        }
        recalculateStatus(event);
        return toParticipantDTO(participant);
    }

    /**
     * Il creatore invita esplicitamente un utente (INVITED).
     */
    public EventParticipantDTO invite(UUID creatorId, UUID eventId, UUID targetUserId) {
        Event event = eventRepository.findActiveById(eventId).orElseThrow(NotFoundException::new);
        if (!event.getCreator().getId().equals(creatorId)) {
            throw new ForbiddenException("Only the creator can send invitations");
        }
        if (!List.of("OPEN", "FULL").contains(event.getStatus())
                || !event.getStartsAt().isAfter(OffsetDateTime.now())) {
            throw new BadRequestException("Invitations are closed for this event");
        }
        if (targetUserId.equals(creatorId)) throw new BadRequestException("Creator is already participating");
        if (participantRepository.existsByEventAndUser(eventId, targetUserId)) {
            throw new BadRequestException("User is already registered or invited");
        }
        User target = userRepository.findById(targetUserId);
        if (target == null) throw new NotFoundException("User not found");
        EventParticipant participant = addParticipantInternal(event, target, "INVITED");
        if (event.getConversation() != null) {
            addChatParticipant(event.getConversation(), target);
            sendEventChatMessage(event, event.getCreator(),
                    "📩 " + event.getCreator().getDisplayName() + " ti ha invitato a: " + event.getTitle());
        }
        notificationService.createNotification(targetUserId, "Invito a un evento",
                event.getCreator().getDisplayName() + " ti ha invitato a \"" + event.getTitle() + "\".",
                NotificationType.EVENT_INVITATION,
                Map.of("type", "EVENT_INVITATION", "eventId", eventId.toString(), "action", "OPEN_EVENT"));
        return toParticipantDTO(participant);
    }

    /**
     * Un utente aggiorna il proprio RSVP (GOING, MAYBE, NOT_GOING).
     */
    public EventParticipantDTO updateRsvp(UUID userId, UUID eventId, String rsvpStatus) {
        Event event = eventRepository.findActiveById(eventId).orElseThrow(NotFoundException::new);
        em.lock(event, LockModeType.PESSIMISTIC_WRITE);
        if (!List.of("OPEN", "FULL").contains(event.getStatus())
                || !event.getStartsAt().isAfter(OffsetDateTime.now())) {
            throw new BadRequestException("RSVP is closed for this event");
        }
        EventParticipant participant = participantRepository.findByEventAndUser(eventId, userId)
                .orElseThrow(() -> new NotFoundException("Participation not found"));
        if (!List.of("GOING", "MAYBE", "NOT_GOING").contains(rsvpStatus)) {
            throw new BadRequestException("Invalid rsvp_status: " + rsvpStatus);
        }
        if ("GOING".equals(rsvpStatus)) {
            boolean full = event.getMaxParticipants() != null
                    && participantRepository.countGoingByEvent(eventId) >= event.getMaxParticipants()
                    && !"GOING".equals(participant.getRsvpStatus());
            if (full) {
                if (!Boolean.TRUE.equals(event.getAllowWaitlist())) {
                    throw new BadRequestException("Event is full and the waitlist is disabled");
                }
                rsvpStatus = "WAITLISTED";
            }
        }
        participant.setRsvpStatus(rsvpStatus);
        participant.setRespondedAt(OffsetDateTime.now());
        if (!"GOING".equals(rsvpStatus)) {
            if ("NOT_GOING".equals(rsvpStatus)) removeChatParticipant(event, userId);
            promoteWaitlist(event);
        }
        recalculateStatus(event);
        return toParticipantDTO(participant);
    }

    /**
     * Un utente abbandona l'evento (rimuove la propria partecipazione).
     */
    public void leave(UUID userId, UUID eventId) {
        Event event = eventRepository.findActiveById(eventId).orElseThrow(NotFoundException::new);
        em.lock(event, LockModeType.PESSIMISTIC_WRITE);
        EventParticipant participant = participantRepository.findByEventAndUser(eventId, userId)
                .orElseThrow(() -> new NotFoundException("Participation not found"));
        if (!event.getStartsAt().isAfter(OffsetDateTime.now())) {
            throw new BadRequestException("Cannot leave an event that has already started");
        }
        participantRepository.delete(participant);
        removeChatParticipant(event, userId);
        promoteWaitlist(event);
        recalculateStatus(event);
        log.info("User {} left event {}", userId, eventId);
    }

    /**
     * Lista partecipanti di un evento, opzionalmente filtrata per stato RSVP.
     */

    /**
     * Participant lists are private: only the event creator or an RSVP participant may view them.
     */
    public void requireParticipantsAccess(UUID eventId, UUID requesterId) {
        Event event = eventRepository.findActiveById(eventId).orElseThrow(NotFoundException::new);
        boolean creator = event.getCreator() != null && requesterId.equals(event.getCreator().getId());
        boolean participant = participantRepository.findByEventAndUser(eventId, requesterId)
                .map(p -> !"NOT_GOING".equals(p.getRsvpStatus()))
                .orElse(false);
        if (!creator && !participant) throw new NotFoundException("Event not found");
    }

    public List<EventParticipantDTO> getParticipants(UUID eventId, String rsvpStatus) {
        List<EventParticipant> participants = rsvpStatus != null
                ? participantRepository.findByEventAndStatus(eventId, rsvpStatus)
                : participantRepository.findByEvent(eventId);

        return participants.stream()
                .map(this::toParticipantDTO)
                .collect(Collectors.toList());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // LOCATION
    // ─────────────────────────────────────────────────────────────────────────

    /** Crea una nuova location. */
    public EventLocationDTO createLocation(UUID userId, EventLocationDTO dto) {
        User creator = userRepository.findById(userId);

        EventLocation location = new EventLocation();
        location.setCreatedBy(creator);
        location.setName(dto.getName());
        location.setAddress(dto.getAddress());
        location.setCity(dto.getCity());
        location.setLat(dto.getLat());
        location.setLng(dto.getLng());
        location.setCourtType(dto.getCourtType() != null ? dto.getCourtType() : "OUTDOOR");
        location.setIsIndoor(dto.getIsIndoor() != null ? dto.getIsIndoor() : false);
        location.setIsPublic(dto.getIsPublic() != null ? dto.getIsPublic() : true);
        location.setCreatedAt(OffsetDateTime.now());

        locationRepository.persist(location);
        log.info("EventLocation '{}' created with id {}", location.getName(), location.getId());
        return toLocationDTO(location);
    }

    /** Lista location pubbliche, opzionalmente filtrate per città. */
    public List<EventLocationDTO> getLocations(String city) {
        List<EventLocation> locations = city != null
                ? locationRepository.findByCity(city)
                : locationRepository.findPublic();

        return locations.stream()
                .map(this::toLocationDTO)
                .collect(Collectors.toList());
    }

    private void addChatParticipant(Conversation conversation, User user) {
        if (conversation == null || conversationParticipantRepository.existsByUserAndConversation(user.getId(), conversation.getId())) return;
        ConversationParticipant cp = new ConversationParticipant();
        cp.setConversation(conversation);
        cp.setUser(user);
        cp.setJoinedAt(OffsetDateTime.now());
        conversationParticipantRepository.persist(cp);
    }

    private void removeChatParticipant(Event event, UUID userId) {
        if (event.getConversation() == null) return;
        ConversationParticipant cp = conversationParticipantRepository.findByUserAndConversation(userId, event.getConversation().getId());
        if (cp != null && !event.getCreator().getId().equals(userId)) conversationParticipantRepository.delete(cp);
    }

    private void sendEventChatMessage(Event event, User sender, String content) {
        if (event.getConversation() == null) return;
        Message message = new Message();
        message.setConversation(event.getConversation());
        message.setSender(sender);
        message.setContent(content);
        message.setMessageType("event");
        message.setCreatedAt(OffsetDateTime.now());
        messageRepository.persist(message);
    }

    private void promoteWaitlist(Event event) {
        while (event.getMaxParticipants() == null
                || participantRepository.countGoingByEvent(event.getId()) < event.getMaxParticipants()) {
            EventParticipant next = participantRepository.findNextWaitlistedByEvent(event.getId()).orElse(null);
            if (next == null) break;
            next.setRsvpStatus("GOING");
            next.setRespondedAt(OffsetDateTime.now());
            notificationService.createNotification(next.getUser().getId(), "Posto disponibile!",
                    "Si è liberato un posto per l'evento \"" + event.getTitle() + "\". Sei stato confermato.",
                    NotificationType.EVENT_WAITLIST_PROMOTED,
                    Map.of("type", "EVENT_WAITLIST_PROMOTED", "eventId", event.getId().toString(), "action", "OPEN_EVENT"));
            sendEventChatMessage(event, event.getCreator(), next.getUser().getDisplayName() + " è entrato tra i partecipanti confermati.");
        }
    }

    private void recalculateStatus(Event event) {
        if ("CANCELLED".equals(event.getStatus()) || "COMPLETED".equals(event.getStatus())) return;
        boolean full = event.getMaxParticipants() != null
                && participantRepository.countGoingByEvent(event.getId()) >= event.getMaxParticipants();
        event.setStatus(full ? "FULL" : "OPEN");
        event.setUpdatedAt(OffsetDateTime.now());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // MAPPER HELPERS
    // ─────────────────────────────────────────────────────────────────────────

    private EventParticipant addParticipantInternal(Event event, User user, String rsvpStatus) {
        EventParticipant participant = new EventParticipant();
        participant.setEvent(event);
        participant.setUser(user);
        participant.setRsvpStatus(rsvpStatus);
        participant.setRespondedAt("GOING".equals(rsvpStatus) ? OffsetDateTime.now() : null);
        participant.setJoinedAt(OffsetDateTime.now());
        participantRepository.persist(participant);
        return participant;
    }

    private EventDTO toDTO(Event e) {
        EventDTO dto = new EventDTO();
        dto.setId(e.getId());
        dto.setCreatorId(e.getCreator().getId());
        dto.setCreatorDisplayName(e.getCreator().getDisplayName());
        dto.setType(e.getType());
        dto.setTitle(e.getTitle());
        dto.setDescription(e.getDescription());
        dto.setStartsAt(e.getStartsAt());
        dto.setEndsAt(e.getEndsAt());
        dto.setMaxParticipants(e.getMaxParticipants());
        dto.setEntryFeeAmount(e.getEntryFeeAmount());
        dto.setEntryFeeCurrency(e.getEntryFeeCurrency());
        dto.setPrizeDescription(e.getPrizeDescription());
        dto.setAllowWaitlist(e.getAllowWaitlist());
        dto.setWaitlistCount((int) participantRepository.countWaitlistedByEvent(e.getId()));
        if (e.getConversation() != null) dto.setConversationId(e.getConversation().getId());
        dto.setStatus(e.getStatus());
        dto.setVisibility(e.getVisibility());
        dto.setTags(e.getTags());
        dto.setCreatedAt(e.getCreatedAt());
        dto.setUpdatedAt(e.getUpdatedAt());
        if (e.getLocation() != null) {
            dto.setLocationId(e.getLocation().getId());
            dto.setLocation(toLocationDTO(e.getLocation()));
        }
        // Count GOING senza caricare la collection
        dto.setParticipantCount((int) participantRepository.countGoingByEvent(e.getId()));
        return dto;
    }

    private EventDTO toDTOWithParticipants(Event e) {
        EventDTO dto = toDTO(e);
        dto.setParticipants(
            e.getParticipants().stream()
                .map(this::toParticipantDTO)
                .collect(Collectors.toList())
        );
        return dto;
    }

    private EventParticipantDTO toParticipantDTO(EventParticipant p) {
        EventParticipantDTO dto = new EventParticipantDTO();
        dto.setId(p.getId());
        dto.setEventId(p.getEvent().getId());
        dto.setUserId(p.getUser().getId());
        dto.setUserDisplayName(p.getUser().getDisplayName());
        dto.setRsvpStatus(p.getRsvpStatus());
        dto.setRespondedAt(p.getRespondedAt());
        dto.setNote(p.getNote());
        dto.setJoinedAt(p.getJoinedAt());
        return dto;
    }

    private EventLocationDTO toLocationDTO(EventLocation l) {
        EventLocationDTO dto = new EventLocationDTO();
        dto.setId(l.getId());
        if (l.getCreatedBy() != null) dto.setCreatedById(l.getCreatedBy().getId());
        dto.setName(l.getName());
        dto.setAddress(l.getAddress());
        dto.setCity(l.getCity());
        dto.setLat(l.getLat());
        dto.setLng(l.getLng());
        dto.setCourtType(l.getCourtType());
        dto.setIsIndoor(l.getIsIndoor());
        dto.setIsPublic(l.getIsPublic());
        dto.setCreatedAt(l.getCreatedAt());
        return dto;
    }
}
