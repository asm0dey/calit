package site.asm0dey.calit.web;

import module java.base;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.qute.CheckedTemplate;
import io.quarkus.qute.TemplateInstance;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.resteasy.reactive.RestForm;
import site.asm0dey.calit.audit.AuditLog;
import site.asm0dey.calit.availability.TimeSlot;
import site.asm0dey.calit.booking.*;
import site.asm0dey.calit.domain.*;
import site.asm0dey.calit.domain.BookingField.FieldType;
import site.asm0dey.calit.domain.MeetingType.FieldMode;
import site.asm0dey.calit.domain.MeetingType.LocationType;
import site.asm0dey.calit.email.MailHealth;
import site.asm0dey.calit.calendar.CalendarRef;
import site.asm0dey.calit.calendar.SelectedCalendar;
import site.asm0dey.calit.google.GoogleCredential;
import site.asm0dey.calit.calendar.WriteTargetResolver;
import site.asm0dey.calit.i18n.*;
import site.asm0dey.calit.notify.ChannelAdmin;
import site.asm0dey.calit.notify.ChannelRejected;
import site.asm0dey.calit.notify.ChannelRow;
import site.asm0dey.calit.notify.NotificationChannel;
import site.asm0dey.calit.notify.NotificationChannelMeetingType;
import site.asm0dey.calit.privacy.PrivacyConfig;
import site.asm0dey.calit.privacy.PrivacyService;
import site.asm0dey.calit.user.AppUser;
import site.asm0dey.calit.user.CurrentOwner;
import site.asm0dey.calit.user.PasswordHasher;
import site.asm0dey.calit.user.Usernames;

@Path("/me")
@RolesAllowed("user")
public class AdminResource {
    @CheckedTemplate
    // S107: Qute @CheckedTemplate signatures pass one arg per template variable; param count is inherent.
    @SuppressWarnings("java:S107")
    public static class Templates {
        public static native TemplateInstance dashboard(
                List<Booking> upcoming,
                long pendingCount,
                String tzScript,
                boolean isAdmin,
                String title,
                String zone,
                MailHealth.Status mailHealth,
                Map<Long, String> setTags
        );

        public static native TemplateInstance meetingTypes(
                List<MeetingType> types,
                List<SelectedCalendar> writeCalendars,
                LocationType[] locationTypes,
                DayOfWeek[] daysOfWeek,
                List<WeekRow> week,
                Long pendingCount,
                boolean isAdmin,
                String username,
                String baseUrl,
                boolean hasShared,
                String error,
                String title
        );

        public static native TemplateInstance shared(
                List<SharedRow> rows,
                String baseUrl,
                Long pendingCount,
                boolean isAdmin,
                String title
        );

        public static native TemplateInstance meetingTypeDetail(
                MeetingType type,
                List<BookingField> fields,
                List<AvailabilityRule> rules,
                List<WeekRow> week,
                List<DateOverride> overrides,
                List<HostRow> hosts,
                List<DurationRow> durations,
                List<SelectedCalendar> writeCalendars,
                String writeCalendarValue,
                boolean writeCalendarDangling,
                boolean meetUnavailable,
                LocationType[] locationTypes,
                FieldType[] fieldTypes,
                DayOfWeek[] daysOfWeek,
                Long pendingCount,
                boolean isAdmin,
                String error,
                String notice,
                String hostTypeaheadScript,
                String title,
                List<ChannelRow> channels,
                String defaultChannelNames,
                Set<Long> selectedChannelIds
        );

        public static native TemplateInstance availability(
                List<AvailabilityRule> rules,
                List<WeekRow> week,
                List<MeetingType> types,
                DayOfWeek[] daysOfWeek,
                Long pendingCount,
                boolean isAdmin,
                String title
        );

        public static native TemplateInstance settings(
                OwnerSettings settings,
                int reminderLeadMinutes,
                Long pendingCount,
                List<String> zones,
                boolean isAdmin,
                String title,
                List<ChannelRow> channels,
                String channelError,
                String channelNotice,
                Integer retentionInstanceDefault,
                String settingsError
        );

        public static native TemplateInstance bookingFields(
                List<BookingField> fields,
                FieldType[] fieldTypes,
                Long pendingCount,
                boolean isAdmin,
                String title
        );

        public static native TemplateInstance dateOverrides(
                List<DateOverride> upcoming,
                List<DateOverride> past,
                List<MeetingType> types,
                Long pendingCount,
                boolean isAdmin,
                String title
        );

        public static native TemplateInstance pending(
                List<Booking> pending,
                String tzScript,
                boolean isAdmin,
                String title,
                String zone
        );

        public static native TemplateInstance manageBooking(
                Booking booking,
                String currentLabel,
                String currentUtcIso,
                List<PublicResource.DaySlots> days,
                String guestsCsv,
                Long pendingCount,
                boolean isAdmin,
                String tzBar,
                String tzScript,
                String calScript,
                String title,
                String titleValue,
                String descriptionValue,
                String titlePlaceholder,
                String descPlaceholder,
                boolean guestsHidden,
                String detailsError,
                int cancelAllCount
        );

        public static native TemplateInstance approvalResult(
                Long pendingCount,
                boolean isAdmin,
                String title,
                String h1,
                String desc
        );

        public static native TemplateInstance inviteCreated(
                MeetingType type,
                String inviteUrl,
                Long pendingCount,
                boolean isAdmin,
                String title
        );

        public static native TemplateInstance removeHostConfirm(
                MeetingType type,
                Long cohostOwnerId,
                String cohostUsername,
                long futureBookingCount,
                Long pendingCount,
                boolean isAdmin,
                String title
        );

        public static native TemplateInstance deleteAccount(
                String title,
                Long pendingCount,
                boolean isAdmin,
                boolean hasPassword,
                String username,
                String error
        );
    }

    /**
     * One row of the Shared page: a multi-host meeting type this owner is a host of, either as the
     * type's CREATOR or as a COHOST — {@code role}/{@code status} are {@link MeetingTypeHost}
     * constants. {@code needsReconnect} flags this owner's own Google connection, not any other
     * host's — see {@link #shared()}. {@code creatorUsername} is the type's CREATOR's username,
     * used for the card's copy-link URL — a co-hosted type's canonical booking link always lives
     * under the creator's username, never this (possibly co-host) owner's.
     */
    public record SharedRow(
            MeetingType type,
            String role,
            String status,
            boolean needsReconnect,
            String creatorUsername
    ) {}

    /**
     * One row of the meeting-type detail page's host list (Task 17): resolves {@link
     * MeetingTypeHost#ownerId} to a display username and this host's own Google reconnect status,
     * so the template never has to look either up.
     */
    public record HostRow(Long ownerId, String username, String role, String status, boolean needsReconnect) {}

    /**
     * One editable row of the allowed-durations table; {@code isDefault} marks the type's own length.
     */
    public record DurationRow(int minutes, Integer before, Integer after, boolean isDefault) {}

    final BookingService bookingService;
    final MeetingHosts meetingHosts;
    final WriteTargetResolver writeTargets;
    final CurrentOwner currentOwner;
    final String baseUrl;
    final SecurityIdentity identity;
    final AdminMessageResolver adminMsgs;
    final AppMessageResolver appMsgs;
    final ActiveLocale activeLocale;
    final MailHealth mailHealth;
    final ChannelAdmin channelAdmin;
    final PrivacyService privacy;
    final PrivacyConfig privacyConfig;
    final PasswordHasher passwordHasher;
    final AuditLog audit;
    final BookingInviteService invites;

    @Inject
    public AdminResource(
            BookingService bookingService,
            MeetingHosts meetingHosts,
            WriteTargetResolver writeTargets,
            CurrentOwner currentOwner,
            SecurityIdentity identity,
            AdminMessageResolver adminMsgs,
            AppMessageResolver appMsgs,
            ActiveLocale activeLocale,
            MailHealth mailHealth,
            ChannelAdmin channelAdmin,
            PrivacyService privacy,
            PrivacyConfig privacyConfig,
            PasswordHasher passwordHasher,
            AuditLog audit,
            BookingInviteService invites,
            @ConfigProperty(name = "app.base-url") String baseUrl,
            @ConfigProperty(name = "calit.reminder.lead-minutes", defaultValue = "1440") int reminderLeadMinutes
    ) {
        this.bookingService = bookingService;
        this.meetingHosts = meetingHosts;
        this.writeTargets = writeTargets;
        this.currentOwner = currentOwner;
        this.identity = identity;
        this.adminMsgs = adminMsgs;
        this.appMsgs = appMsgs;
        this.activeLocale = activeLocale;
        this.mailHealth = mailHealth;
        this.channelAdmin = channelAdmin;
        this.privacy = privacy;
        this.privacyConfig = privacyConfig;
        this.passwordHasher = passwordHasher;
        this.audit = audit;
        this.invites = invites;
        this.baseUrl = baseUrl;
        this.reminderLeadMinutes = reminderLeadMinutes;
    }

    /**
     * True when the logged-in user holds the site-admin role (drives the Users nav link).
     */
    private boolean isAdmin() {
        return identity.hasRole("admin");
    }

    /**
     * Returns the localized admin message bundle for the current request's locale.
     */
    private AdminMessages m() {
        return adminMsgs.forLocale(activeLocale.current());
    }

    /**
     * Renders {@code e}'s message localized: a {@link HostRuleException} carries a message key +
     * args resolved against the current locale's {@link AdminMessages}; any other {@link
     * IllegalStateException} is assumed to already carry a localized message (see {@code m()}
     * call sites in this class) and is rendered via {@link Throwable#getMessage()} as-is.
     */
    private String localizedMessage(IllegalStateException e) {
        if (e instanceof HostRuleException hre) {
            return switch (hre.messageKey) {
                case "adm_hosts_error_cap" -> m().adm_hosts_error_cap((int) hre.args[0]);
                case "adm_hosts_error_slug_owned" -> m()
                    .adm_hosts_error_slug_owned((String) hre.args[0], (String) hre.args[1]);
                case "adm_hosts_error_slug_cohosts" -> m()
                    .adm_hosts_error_slug_cohosts((String) hre.args[0], (String) hre.args[1]);
                case "adm_hosts_error_slug_across" -> m().adm_hosts_error_slug_across((String) hre.args[0]);
                case "adm_detail_error_duration_positive" -> m().adm_detail_error_duration_positive();
                case "adm_detail_error_multi_slot_range" -> m().adm_detail_error_multi_slot_range();
                case "adm_detail_error_range" -> m()
                    .adm_detail_error_range((String) hre.args[0], (int) hre.args[1], (int) hre.args[2]);
                default -> e.getMessage();
            };
        }
        return e.getMessage();
    }

    final int reminderLeadMinutes;
    // Mirrors PublicResource.daySlots formatting; the client TZ script relabels to the viewer's zone,
    // so this server label is only a fallback. ponytail: extract a shared helper if a 3rd consumer appears.
    private static final DateTimeFormatter MANAGE_DATE_FMT = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy");
    private static final DateTimeFormatter MANAGE_TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");
    private static final String PENDING_BY_OWNER_QUERY = "ownerId = ?1 and status = ?2 order by startUtc";

    /**
     * Available slots for a meeting type as an ordered per-day list (reuses the public view
     * records), at a caller-chosen {@code durationMinutes} rather than the type's own default —
     * mirrors {@link PublicResource#daySlots(MeetingType, int)}. The owner-side reschedule grid
     * (see {@link #renderManage}) must be drawn at the BOOKING's own length, not the type's
     * default: {@code POST /me/bookings/{id}/reschedule} re-checks at
     * {@link BookingService#lengthOf}, so a grid drawn at any other length can offer a slot that
     * re-check then rejects (a bare 409 on a slot the page just drew).
     */
    private List<PublicResource.DaySlots> daySlots(MeetingType type, int durationMinutes) {
        ZoneId zone = ZoneId.of(OwnerSettings.forOwner(type.ownerId).timezone);
        var from = LocalDate.now(zone);
        LocalDate to = from.plusDays(type.horizonDays);
        Map<String, PublicResource.DaySlots> byIso = new LinkedHashMap<>();
        for (TimeSlot slot : bookingService.availableSlots(type, from, to, Set.of(), durationMinutes)) {
            String isoDate = slot.start().toLocalDate().toString();
            var day = byIso.computeIfAbsent(isoDate, k -> new PublicResource.DaySlots(
                    k,
                    slot.start().format(MANAGE_DATE_FMT.withLocale(activeLocale.current())),
                    new ArrayList<>()
            ));
            day
                .slots()
                .add(
                        new PublicResource.SlotView(
                                slot.start().format(MANAGE_TIME_FMT),
                                slot.start().toInstant().toString()
                        )
                );
        }
        return new ArrayList<>(byIso.values());
    }

    /**
     * Pending-approval count for the shared admin nav badge.
     */
    private long pendingCount() {
        return Booking.count("ownerId = ?1 and status = ?2", currentOwner.id(), BookingStatus.PENDING);
    }

    /**
     * The CURRENT owner's stored timezone, for the no-JS {@code display:when(...)} fallback on
     * /me pages -- never a global default or another owner's row (owner-scoping invariant).
     * "UTC" when settings aren't configured yet or the row's timezone is {@code null}. If the
     * row's timezone is a non-null blank string, that blank string is returned verbatim here; the
     * "UTC" fallback for that case happens one layer down, inside {@code DisplayExtensions.when}'s
     * catch block.
     */
    private String ownerZone() {
        OwnerSettings s = OwnerSettings.forOwner(currentOwner.id());
        return (s == null || s.timezone == null) ? "UTC" : s.timezone;
    }

    /**
     * {@link #ownerZone()} parsed, for "is this date in the past?" comparisons. A null, blank or
     * unparseable stored timezone falls back to UTC rather than 500ing the page — the same
     * defensive posture {@code DisplayExtensions.when} takes for the no-JS time fallback.
     *
     * <p>This deliberately does NOT reuse {@link OwnerSettings#coerceZone}: that allowlist gates
     * every write path and flattens anything outside the JDK's named zone ids (including offset
     * ids like {@code +03:00}) to UTC, so a stored value it wouldn't accept should be unreachable
     * here anyway. This method is intentionally more permissive — it accepts any id
     * {@link ZoneId#of} can parse, offset ids included — because a raw try/catch around the parse
     * is a strictly weaker (and cheaper) requirement than re-deriving {@code coerceZone}'s
     * allowlist just to fall back to the same UTC default.
     */
    private ZoneId ownerZoneId() {
        try {
            return ZoneId.of(ownerZone());
        } catch (DateTimeException _) {
            return ZoneOffset.UTC;
        }
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance dashboard() {
        // Upcoming confirmed bookings, soonest first. PENDING ones live in the approval queue
        // (GET /me/pending), not here.
        List<Booking> upcoming = Booking.list(
                "ownerId = ?1 and status = ?2 and startUtc >= ?3 order by startUtc",
                currentOwner.id(),
                BookingStatus.CONFIRMED,
                Instant.now()
        );
        var pendingCount = pendingCount();
        return Templates.dashboard(
                upcoming,
                pendingCount,
                Layout.TZ_SCRIPT,
                isAdmin(),
                m().adm_dashboard_title(),
                ownerZone(),
                mailHealth.status(),
                setTags(upcoming)
        );
    }

    /**
     * "k of N" for each upcoming row that belongs to a Booking set, counted over this owner's rows of that set.
     */
    private Map<Long, String> setTags(List<Booking> upcoming) {
        var m = appMsgs.forLocale(activeLocale.current());
        Map<Long, String> tags = new HashMap<>();
        upcoming
            .stream()
            .map(b -> b.setId)
            .filter(Objects::nonNull)
            .distinct()
            .forEach(setId -> {
                List<Booking> mine =
                        Booking
                    .<Booking>set(setId)
                    .stream()
                    .filter(r -> r.ownerId.equals(currentOwner.id()))
                    .toList();
                for (int i = 0; i < mine.size(); i++) {
                    tags.put(mine.get(i).id, m.pub_set_k_of_n(i + 1, mine.size()));
                }
            });
        return tags;
    }

    /**
     * This owner's SINGLE-host meeting types only — multi-host types (whether created or co-hosted
     * by this owner) live on the Shared page instead. Includes secret types (owner view).
     */
    private List<MeetingType> singleHostTypes() {
        List<MeetingType> all = MeetingType.listForOwner(currentOwner.id());
        // One query for the multi-host set instead of isMultiHost() (a COUNT) per type.
        Set<Long> multi = MeetingTypeHost.multiHostTypeIdsIn(all.stream().map(t -> t.id).toList());
        return all.stream().filter(t -> !multi.contains(t.id)).toList();
    }

    /**
     * True when this owner is a host (CREATOR or COHOST) of any multi-host type — drives the Main-page "Shared" link.
     */
    private boolean hasShared() {
        return MeetingTypeHost.count(
                "ownerId = ?1 and (role = ?2 or role = ?3)",
                currentOwner.id(),
                MeetingTypeHost.CREATOR,
                MeetingTypeHost.COHOST
        ) > 0;
    }

    /**
     * Re-render the Main meeting-types page (shared by the GET and every mutating POST below).
     */
    private TemplateInstance renderMeetingTypes() {
        return renderMeetingTypes(null);
    }

    /**
     * Re-render the Main meeting-types page with an error alert (create's slug-collision guard).
     */
    private TemplateInstance renderMeetingTypes(String error) {
        // Pass LocationType.values() so the form can render the location dropdown options.
        return Templates.meetingTypes(
                singleHostTypes(),
                SelectedCalendar.<SelectedCalendar>list("ownerId = ?1 order by summary", currentOwner.id()),
                allowedLocationTypes(),
                DayOfWeek.values(),
                WeekRow.blank(),
                pendingCount(),
                isAdmin(),
                currentOwner.require().username,
                baseUrl,
                hasShared(),
                error,
                m()
                    // includes secret
                    .adm_meetingTypes_title()
        );
    }

    @GET
    @Path("/meeting-types")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance meetingTypes() {
        return renderMeetingTypes();
    }

    /**
     * This owner's own Google reconnect status — used for every {@link SharedRow} on the Shared
     * page, since every row there reflects THIS owner's participation (as creator or co-host), not
     * some other host's account.
     */
    private boolean ownerNeedsReconnect() {
        return GoogleCredential.hasPendingReconnect(currentOwner.id());
    }

    @GET
    @Path("/shared")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance shared() {
        var needsReconnect = ownerNeedsReconnect();
        String ownUsername = currentOwner.require().username;
        List<SharedRow> rows = new ArrayList<>();
        // Creator side: this owner's own multi-host types. One query for the multi-host set instead
        // of isMultiHost() (a COUNT) per type.
        List<MeetingType> ownTypes = MeetingType.listForOwner(currentOwner.id());
        Set<Long> multi = MeetingTypeHost.multiHostTypeIdsIn(ownTypes.stream().map(t -> t.id).toList());
        for (MeetingType t : ownTypes) {
            if (multi.contains(t.id)) {
                // This owner IS the creator here (listForOwner filters by t.ownerId), so the
                // canonical link's username is this owner's own username.
                rows.add(
                        new SharedRow(t, MeetingTypeHost.CREATOR, MeetingTypeHost.ACCEPTED, needsReconnect, ownUsername)
                );
            }
        }
        // Co-host side: batch the type + creator-username lookups (was findById + AppUser.findById
        // per co-host row) into one query each, keyed by id.
        List<MeetingTypeHost> cohostRows = MeetingTypeHost.cohostedTypesFor(currentOwner.id());
        if (!cohostRows.isEmpty()) {
            List<Long> typeIds = cohostRows.stream().map(h -> h.meetingTypeId).toList();
            Map<Long, MeetingType> typeById =
                    MeetingType.<MeetingType>list("id in ?1", typeIds).stream().collect(Collectors.toMap(t -> t.id, t -> t)
            );
            Set<Long> creatorIds = typeById
                .values()
                .stream()
                .map(t -> t.ownerId)
                .collect(Collectors.toSet());
            Map<Long, String> usernameById = creatorIds.isEmpty()
                    ? Map.of()
                    : AppUser
                .<AppUser>list("id in ?1", creatorIds)
                .stream()
                .collect(Collectors.toMap(u -> u.id, u -> u.username));
            for (MeetingTypeHost h : cohostRows) {
                MeetingType t = typeById.get(h.meetingTypeId);
                if (t != null) {
                    String creatorUsername = usernameById.getOrDefault(t.ownerId, "");
                    rows.add(new SharedRow(t, MeetingTypeHost.COHOST, h.status, needsReconnect, creatorUsername));
                }
            }
        }
        return Templates.shared(rows, baseUrl, pendingCount(), isAdmin(), m().adm_shared_title());
    }

    @POST
    @Path("/meeting-types")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance createMeetingType(
            @RestForm String name,
            @RestForm String slug,
            @RestForm String description,
            @RestForm int durationMinutes,
            @RestForm @DefaultValue("0") int bufferBeforeMinutes,
            @RestForm @DefaultValue("0") int bufferAfterMinutes,
            @RestForm String secret,
            @RestForm int minNoticeMinutes,
            @RestForm int horizonDays,
            @RestForm String locationType,
            @RestForm String locationDetail,
            @RestForm String slotIntervalMinutes,
            @RestForm String requiresApproval,
            @RestForm @DefaultValue("REQUIRED") String nameMode,
            @RestForm @DefaultValue("OPTIONAL") String guestsMode,
            @RestForm String multiSlotMode,
            @RestForm String multiSlotMin,
            @RestForm String multiSlotMax,
            @RestForm String multiSlotExact,
            @RestForm String multiSlotSameDay,
            @RestForm String writeCalendar,
            MultivaluedMap<String, String> form
    ) {
        // Whole unit-of-work in its own tx that commits BEFORE renderMeetingTypes() below, so no
        // pooled DB connection is held across the Qute render (issue #75). A slug guard rejection
        // (IllegalStateException) rolls back the empty tx — no half-created row — and renders the
        // error page outside any transaction.
        try {
            QuarkusTransaction
                .requiringNew()
                .run(() -> {
                    MeetingType t = new MeetingType();
                    t.ownerId = currentOwner.id();
                    t.name = name;
                    String slugBase = Slugs.slugify((slug == null || slug.isBlank()) ? name : slug);
                    t.slug = Slugs.uniqueMeetingTypeSlug(currentOwner.id(), slugBase, null);
                    // Task 17 slug guards -- validated on the transient (unpersisted) t.
                    // assertSlugFreeAcrossHosts is always a no-op here (a brand-new type has no host
                    // rows yet); kept for parity with editMeetingType below.
                    assertNoOwnerSlugCollision(t.slug);
                    meetingHosts.assertSlugFreeAcrossHosts(t, t.slug);
                    var ref = requireOwnedCalendar(writeCalendar);
                    t.overrideAccountId = ref == null ? null : ref.accountId();
                    t.overrideRemoteCalendarId = ref == null ? null : ref.remoteCalendarId();
                    applyEditableFields(
                            t,
                            description,
                            durationMinutes,
                            bufferBeforeMinutes,
                            bufferAfterMinutes,
                            secret,
                            minNoticeMinutes,
                            horizonDays,
                            locationType,
                            locationDetail,
                            slotIntervalMinutes,
                            requiresApproval,
                            nameMode,
                            guestsMode,
                            multiSlotMode,
                            multiSlotMin,
                            multiSlotMax,
                            multiSlotExact,
                            multiSlotSameDay
                    );
                    // need the generated id before scoping child rules/overrides to it
                    t.persist();
                    persistFrames(t.ownerId, t.id, form);
                    createInitialDateOverride(t.ownerId, t.id, form);
                });
        } catch (IllegalStateException e) {
            return renderMeetingTypes(localizedMessage(e));
        }
        return renderMeetingTypes();
    }

    // ponytail: fixed ceilings, not config — move to MeetingType if an owner ever needs more.
    static final int MAX_BUFFER_MINUTES = 24 * 60;
    static final int MAX_MIN_NOTICE_MINUTES = 365 * 24 * 60;
    static final int MAX_HORIZON_DAYS = 730;

    private static int inRange(int value, int min, int max, String label) {
        if (value < min || value > max) {
            throw new HostRuleException("adm_detail_error_range", label, min, max);
        }
        return value;
    }

    private static int parseIntOr(String raw, int fallback) {
        try {
            return Integer.parseInt(raw.strip());
        } catch (NumberFormatException _) {
            return fallback;
        }
    }

    /**
     * Copy the editable scheduling fields shared by create + edit from the submitted form params.
     * Name/slug are handled separately by each caller (they differ in uniqueness/guard handling).
     */
    private void applyEditableFields(
            MeetingType t,
            String description,
            int durationMinutes,
            int bufferBeforeMinutes,
            int bufferAfterMinutes,
            String secret,
            int minNoticeMinutes,
            int horizonDays,
            String locationType,
            String locationDetail,
            String slotIntervalMinutes,
            String requiresApproval,
            String nameMode,
            String guestsMode,
            String multiSlotMode,
            String multiSlotMin,
            String multiSlotMax,
            String multiSlotExact,
            String multiSlotSameDay
    ) {
        // A zero or negative duration is not a cosmetic error: the slot cadence falls back to the
        // shortest allowed length, so it makes the step zero and SlotService's loops never advance --
        // an unbounded allocation loop that pins the request thread (calit-xjrg). Refuse it here; the
        // input's min= attribute is a hint to a browser, not a guard against a POST.
        if (durationMinutes <= 0) {
            throw new HostRuleException("adm_detail_error_duration_positive");
        }
        t.durationMinutes = durationMinutes;
        // Same story for the rest: min= is a browser hint. Negatives corrupt slot math, a zero cadence
        // never advances, and an unbounded horizon makes the public page enumerate years of slots.
        t.bufferBeforeMinutes = inRange(
                bufferBeforeMinutes,
                0,
                MAX_BUFFER_MINUTES,
                m().adm_detail_label_buffer_before()
        );
        t.bufferAfterMinutes = inRange(bufferAfterMinutes, 0, MAX_BUFFER_MINUTES, m().adm_detail_label_buffer_after());
        // unchecked checkbox sends no value
        t.secret = "on".equals(secret);
        t.minNoticeMinutes = inRange(minNoticeMinutes, 0, MAX_MIN_NOTICE_MINUTES, m().adm_detail_label_min_notice());
        t.horizonDays = inRange(horizonDays, 0, MAX_HORIZON_DAYS, m().adm_detail_label_horizon());
        t.locationType = parseLocationType(locationType, t);
        t.locationDetail = (locationDetail == null || locationDetail.isBlank()) ? null : locationDetail;
        // The owner-authored note shown to bookers (GH #128). Blank clears it back to "no note",
        // which is what both public renders test for.
        t.description = (description == null || description.isBlank()) ? null : description;
        // Slot cadence: blank = back-to-back (null → falls back to durationMinutes).
        t.slotIntervalMinutes = (slotIntervalMinutes == null || slotIntervalMinutes.isBlank())
                ? null
                : inRange(
                        parseIntOr(slotIntervalMinutes, 0),
                        1,
                        MAX_BUFFER_MINUTES,
                        m().adm_detail_label_slot_interval()
        );
        t.requiresApproval = "on".equals(requiresApproval);
        // Built-in invitee fields (GH #130). A blank or unknown value falls back to the default; guests
        // can't be REQUIRED, so anything but HIDDEN collapses to OPTIONAL.
        t.nameMode = fieldMode(nameMode, FieldMode.REQUIRED);
        t.guestsMode = fieldMode(guestsMode, FieldMode.OPTIONAL) == FieldMode.HIDDEN
                ? FieldMode.HIDDEN
                : FieldMode.OPTIONAL;
        applyMultiSlot(t, multiSlotMode, multiSlotMin, multiSlotMax, multiSlotExact, multiSlotSameDay);
    }

    /**
     * Several sessions per booking: blank/unknown mode is Off (both bounds null, same-day cleared);
     * a range is 1 &le; min &le; max &le; 5; an exact package stores min = max = N with 2 &le; N &le; 5.
     */
    private static void applyMultiSlot(MeetingType t, String mode, String min, String max, String exact, String sameDay) {
        int lo;
        int hi;
        switch (mode == null ? "off" : mode) {
            case "range" -> {
                lo = parseIntOr(min == null ? "" : min, 0);
                hi = parseIntOr(max == null ? "" : max, 0);
                if (lo < 1 || hi > 5 || lo > hi) {
                    throw new HostRuleException("adm_detail_error_multi_slot_range");
                }
            }
            case "exact" -> {
                lo = hi = parseIntOr(exact == null ? "" : exact, 0);
                if (lo < 2 || lo > 5) {
                    throw new HostRuleException("adm_detail_error_multi_slot_range");
                }
            }
            default -> {
                t.multiSlotMin = null;
                t.multiSlotMax = null;
                t.multiSlotSameDay = false;
                return;
            }
        }
        t.multiSlotMin = lo;
        t.multiSlotMax = hi;
        t.multiSlotSameDay = "on".equals(sameDay);
    }

    /**
     * {@code FieldMode.valueOf} that answers a crafted POST with the default instead of a 500.
     */
    private static FieldMode fieldMode(String raw, FieldMode fallback) {
        try {
            return FieldMode.valueOf(raw);
        } catch (IllegalArgumentException | NullPointerException _) {
            return fallback;
        }
    }

    /**
     * Task 17: a slug this owner picks for their OWN type must not collide with a type they
     * co-host under someone else's ownership — {@link MeetingType#resolveForAlias} tries the
     * owner's own type first, so the new own-type would silently shadow the cohosted one at the
     * same {@code /{username}/{slug}} alias.
     */
    private void assertNoOwnerSlugCollision(String slug) {
        for (MeetingTypeHost h : MeetingTypeHost.cohostedTypesFor(currentOwner.id())) {
            MeetingType other = MeetingType.findById(h.meetingTypeId);
            if (other != null && other.slug.equals(slug)) {
                throw new IllegalStateException(m().adm_hosts_error_slug_owned_cohost(slug));
            }
        }
    }

    /**
     * Parse a submitted {@code "credentialId:googleCalendarId"} write-override choice, or null for
     * "use my write target". A pair that is not one of THIS owner's selected calendars is refused —
     * server-side, not UI-only — so a crafted POST can never point a type at someone else's calendar.
     */
    private CalendarRef requireOwnedCalendar(String raw) {
        CalendarRef ref = WriteTargetResolver.parseRef(raw);
        if (ref != null && !writeTargets.owns(currentOwner.id(), ref)) {
            throw new IllegalStateException(m().adm_detail_error_write_calendar_unknown());
        }
        return ref;
    }

    /**
     * How many upcoming bookings of {@code type} already have a Mirror event on a calendar other
     * than {@code newTarget} — the EFFECTIVE calendar after this save, so callers clearing an
     * override pass the write target, not null. Those events stay where they were created
     * (calit-rma2 addresses each booking by its stored ref) and the count drives the "they stay
     * behind" notice. A booking with no stored calendar id counts too: it predates V26.
     *
     * @implNote Deliberately scoped by {@code meetingTypeId} only, not by any Host's {@code
     *     ownerId}: on a shared type, "bookings that stay behind" is a property of the TYPE, not of
     *     whichever Host is saving (see the comment in {@code SharedMeetingsResource.saveBuffers}) —
     *     a query narrowed to one Host's own rows would silently under-count. This method trusts
     *     {@code type} to already be authorization-checked by its caller ({@code
     *     AdminResource.requireType} or {@code SharedMeetingsResource.requireAcceptedHost}); the
     *     package visibility and {@code static} modifier are not themselves an authorization check.
     */
    static long bookingsStayingBehind(MeetingType type, CalendarRef newTarget) {
        String newCalendarId = newTarget == null ? null : newTarget.remoteCalendarId();
        return Booking.count(
                "meetingTypeId = ?1 and status in ?2 and startUtc > ?3 and eventId is not null "
                + "and (calendarRemoteId is null or calendarRemoteId <> ?4)",
                type.id,
                List.of(BookingStatus.CONFIRMED, BookingStatus.PENDING),
                Instant.now(),
                newCalendarId == null ? "" : newCalendarId
        );
    }

    /**
     * Optional per-type date override captured on the create form: a single overrideDate
     * plus parallel windowStart[]/windowEnd[] arrays. Blank OR unparseable date → no override
     * (crafted/garbage input must never 500 the whole meeting-type create); a date with no
     * (non-blank) windows → day off.
     */
    private void createInitialDateOverride(Long ownerId, Long typeId, MultivaluedMap<String, String> form) {
        String date = form.getFirst("overrideDate");
        if (date == null || date.isBlank()) {
            return;
        }
        LocalDate overrideDate;
        try {
            overrideDate = LocalDate.parse(date);
        } catch (DateTimeParseException _) {
            // unparseable date — skip the override rather than fail the whole create
            return;
        }
        DateOverride o = new DateOverride();
        o.ownerId = ownerId;
        o.meetingTypeId = typeId;
        o.overrideDate = overrideDate;
        // need the generated id before persisting child windows
        o.persist();
        persistWindows(o.id, form);
    }

    /**
     * The override forms render exactly this many window rows; a crafted POST gets no more.
     */
    static final int MAX_OVERRIDE_WINDOWS = 3;

    /**
     * Zip parallel {@code windowStart[]}/{@code windowEnd[]} form arrays into
     * {@link DateOverrideWindow} rows under a persisted {@link DateOverride}; a row with a blank,
     * unparseable or inverted/zero-length start/end is skipped (none → zero windows = day off) and at
     * most {@link #MAX_OVERRIDE_WINDOWS} are kept — a single bad window must never 500 the whole save,
     * matching {@link #persistFrames}. Shared with {@code SharedMeetingsResource}.
     */
    static void persistWindows(Long dateOverrideId, MultivaluedMap<String, String> form) {
        List<String> starts = form.getOrDefault("windowStart", List.of());
        List<String> ends = form.getOrDefault("windowEnd", List.of());
        var kept = 0;
        for (var i = 0; i < starts.size() && i < ends.size(); i++) {
            if (kept == MAX_OVERRIDE_WINDOWS) {
                break;
            }
            if (starts.get(i).isBlank() || ends.get(i).isBlank()) {
                continue;
            }
            LocalTime start;
            LocalTime end;
            try {
                start = LocalTime.parse(starts.get(i));
                end = LocalTime.parse(ends.get(i));
            } catch (DateTimeParseException _) {
                // unparseable window — skip it rather than 500 the whole save
                continue;
            }
            if (!end.isAfter(start)) {
                // drop zero-length / inverted windows
                continue;
            }
            DateOverrideWindow w = new DateOverrideWindow();
            w.dateOverrideId = dateOverrideId;
            w.startTime = start;
            w.endTime = end;
            w.persist();
            kept++;
        }
    }

    @POST
    @Path("/meeting-types/{id}/toggle")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance toggleActive(@PathParam("id") Long id) {
        // Commit the flip in its own tx (entity loaded + dirty-checked inside), so the pooled DB
        // connection is released BEFORE renderMeetingTypes() below runs — no connection held across
        // the Qute render (issue #75).
        QuarkusTransaction.requiringNew().run(() -> {
            MeetingType t = requireType(id);
            t.active = !t.active;
        });
        return renderMeetingTypes();
    }

    /**
     * Mints a single-use invite for one of this owner's meeting types and shows its URL once; only
     * the hash is stored, so the link cannot be shown again.
     */
    @POST
    @Path("/meeting-types/{id}/invites")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance generateInvite(@PathParam("id") Long id) {
        var type = QuarkusTransaction
            .requiringNew()
            .call(() -> requireType(id));
        var token = invites.issue(currentOwner.id(), id, Instant.now());
        var url = baseUrl + "/" + currentOwner.require().username + "?invite=" + token;
        return Templates.inviteCreated(type, url, pendingCount(), isAdmin(), m().adm_invite_created_title());
    }

    @POST
    @Path("/meeting-types/{id}/delete")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance deleteMeetingType(@PathParam("id") Long id) {
        boolean deleted = QuarkusTransaction
            .requiringNew()
            .call(() -> {
                requireType(id);
                // booking.meeting_type_id cascades (V34), so deleting a type deletes its bookings -- every
                // host's row of a group booking included. An upcoming one would vanish with no mail to
                // anyone and its Mirror event left behind, so refuse until it is cancelled. Counted across
                // all owners on purpose: co-hosts' rows carry this (creator's) type id too.
                if (Booking.count(
                        "meetingTypeId = ?1 and endUtc > ?2 and status in ?3",
                        id,
                        Instant.now(),
                        List.of(BookingStatus.PENDING, BookingStatus.CONFIRMED)
                ) > 0) {
                    return false;
                }
                MeetingType.deleteById(id);
                return true;
            });
        return deleted ? renderMeetingTypes() : renderMeetingTypes(m().adm_meetingTypes_error_delete_upcoming());
    }

    /**
     * Date overrides scoped to one meeting type, each with its (transient) windows loaded.
     */
    private List<DateOverride> overridesForType(Long typeId) {
        return withWindows(DateOverride.list("meetingTypeId = ?1 order by overrideDate", typeId));
    }

    /**
     * Loads each override's (transient) {@code windows} in ONE query for the whole list instead of
     * one-per-override (N+1). Preserves the given override ordering and per-override start-time
     * window ordering. Overrides with no windows get an empty list (day off).
     */
    static List<DateOverride> withWindows(List<DateOverride> overrides) {
        if (overrides.isEmpty()) {
            return overrides;
        }
        List<Long> ids = overrides.stream().map(o -> o.id).toList();
        Map<Long, List<DateOverrideWindow>> byOverride = DateOverrideWindow
            .<DateOverrideWindow>list("dateOverrideId in ?1 order by startTime asc", ids)
            .stream()
            .collect(Collectors.groupingBy(w -> w.dateOverrideId));
        for (DateOverride o : overrides) {
            o.windows = byOverride.getOrDefault(o.id, List.of());
        }
        return overrides;
    }

    /**
     * Location types offered on the create form, where no type (hence no override) exists yet: the
     * owner's write target decides whether GOOGLE_MEET can be offered. Drops GOOGLE_MEET when that
     * calendar can't mint Meet links, so the option is never even shown (it would 400 at booking).
     */
    private LocationType[] allowedLocationTypes() {
        if (writeTargets.blocksMeet(currentOwner.id(), null)) {
            return Arrays
                .stream(LocationType.values())
                .filter(lt -> lt != LocationType.GOOGLE_MEET)
                .toArray(LocationType[]::new);
        }
        return LocationType.values();
    }

    /**
     * Enforces the Meet gate for the actual write (the edit/detail form always shows every location
     * type so a stale value still renders, and crafted POSTs to either form must not slip through):
     * GOOGLE_MEET is rejected when the calendar this type writes on — its own override, else the
     * owner's write target — can't create Meet links.
     */
    private LocationType parseLocationType(String locationType, MeetingType type) {
        LocationType lt = LocationType.valueOf(locationType);
        if (lt == LocationType.GOOGLE_MEET && writeTargets.blocksMeet(currentOwner.id(), type)) {
            // IllegalStateException, not BadRequestException: both save handlers already catch it
            // and re-render the localized form. A BadRequestException had no ExceptionMapper, so
            // the Host got a blank, unlocalized 400 and lost the page (calit-w7gq).
            throw new IllegalStateException(m().adm_detail_error_location_meet_unsupported());
        }
        return lt;
    }

    /**
     * Load a meeting type or 404 — shared guard for detail-scoped GET/POST handlers.
     */
    private MeetingType requireType(Long id) {
        MeetingType t = MeetingType.findById(id);
        if (t == null || !t.ownerId.equals(currentOwner.id())) {
            throw new NotFoundException("No meeting type " + id);
        }
        return t;
    }

    /**
     * Re-render the detail page for one meeting type (shared by every detail-scoped handler).
     */
    private TemplateInstance detailInstance(Long id) {
        return detailInstance(id, null, null);
    }

    /**
     * Re-render the detail page with an error alert (co-host add + slug-collision guards).
     */
    private TemplateInstance detailInstance(Long id, String error) {
        return detailInstance(id, error, null);
    }

    /**
     * Re-render the detail page with an error and/or an informational notice.
     */
    private TemplateInstance detailInstance(Long id, String error, String notice) {
        MeetingType t = requireType(id);
        List<BookingField> fields = BookingField.list("meetingTypeId = ?1 order by position", id);
        List<AvailabilityRule> rules = AvailabilityRule.list("meetingTypeId = ?1 order by dayOfWeek", id);
        // Issue #127: a type with no hours of its own inherits the global week, so PREFILL its grid
        // with those hours. Saving then materializes "same as global" instead of silently closing
        // every day the host never touched (the grid is the type's whole week once any row exists).
        List<DateOverride> overrides = overridesForType(id);
        var override = writeTargets.writeOverride(currentOwner.id(), t);
        var writeCalendars = SelectedCalendar.<SelectedCalendar>list("ownerId = ?1 order by summary", currentOwner.id());
        var writeCalendarDangling = override != null && !writeTargets.owns(currentOwner.id(), override);
        var writeCalendarValue = WriteTargetResolver.writeCalendarValue(override, writeCalendarDangling);
        String title = m().adm_meetingTypeDetail_title_prefix().stripTrailing() + " " + t.name;
        // Routing override view model. Only THIS owner's channels are offered, and only links
        // naming one of them count as a selection -- a co-host's links on the same type are
        // neither shown nor touched here (ChannelRouter applies the same per-host filter on read).
        List<ChannelRow> channels = channelRows();
        Set<Long> ownChannelIds = channels.stream().map(ChannelRow::id).collect(Collectors.toSet());
        Set<Long> selectedChannelIds = NotificationChannelMeetingType
            .linkedChannelIds(id)
            .stream()
            .filter(ownChannelIds::contains)
            .collect(Collectors.toSet());
        // Joined here rather than in the template: a Qute loop cannot tell whether the channel AFTER
        // the current one will also be rendered, so filtering inside it leaves a trailing separator.
        String defaultChannelNames = channels
            .stream()
            .filter(ChannelRow::defaultEnabled)
            .map(ChannelRow::label)
            .collect(Collectors.joining(", "));
        return Templates.meetingTypeDetail(
                t,
                fields,
                rules,
                weekRows(rules.isEmpty() ? globalRules() : rules),
                overrides,
                hostRows(t),
                durationRows(t),
                writeCalendars,
                writeCalendarValue,
                writeCalendarDangling,
                writeTargets.meetUnavailable(currentOwner.id(), t),
                LocationType.values(),
                FieldType.values(),
                DayOfWeek.values(),
                pendingCount(),
                isAdmin(),
                error,
                notice,
                Layout.HOST_TYPEAHEAD_SCRIPT,
                title,
                channels,
                defaultChannelNames,
                selectedChannelIds
        );
    }

    /**
     * This type's allowed-durations rows, one per member of the union (Task 2's {@link
     * MeetingTypeDuration#allowedDurations}) so the default always appears even when the table
     * itself is empty. See {@code docs/adr/0003-a-meeting-types-duration-doubles-as-its-default.md}.
     */
    private List<DurationRow> durationRows(MeetingType t) {
        List<DurationRow> rows = new ArrayList<>();
        for (int minutes : MeetingTypeDuration.allowedDurations(t)) {
            MeetingTypeDuration row = MeetingTypeDuration.findRow(t.id, minutes);
            rows.add(
                    new DurationRow(
                            minutes,
                            row == null ? null : row.bufferBeforeMinutes,
                            row == null ? null : row.bufferAfterMinutes,
                            minutes == t.durationMinutes
                    )
            );
        }
        return rows;
    }

    /**
     * This type's host rows for the Hosts tokenfield. A plain single-host type holds no {@link
     * MeetingTypeHost} rows at all (the CREATOR row is only materialized once a co-host is added,
     * and removed again once the last co-host is removed -- see {@link
     * MeetingHosts}), so a synthetic CREATOR row for the current owner
     * is prepended whenever no real CREATOR row is present. This keeps the owner's chip always
     * visible, whether the type is single- or multi-host.
     */
    private List<HostRow> hostRows(MeetingType type) {
        List<HostRow> rows = new ArrayList<>();
        for (MeetingTypeHost h : MeetingTypeHost.forType(type.id)) {
            AppUser u = AppUser.findById(h.ownerId);
            rows.add(
                    new HostRow(
                            h.ownerId,
                            u != null ? u.username : "?",
                            h.role,
                            h.status,
                            GoogleCredential.hasPendingReconnect(h.ownerId)
                    )
            );
        }
        boolean hasCreatorRow = rows
            .stream()
            .anyMatch(h -> MeetingTypeHost.CREATOR.equals(h.role()));
        if (!hasCreatorRow) {
            AppUser owner = currentOwner.require();
            rows.addFirst(
                    new HostRow(
                            owner.id,
                            owner.username,
                            MeetingTypeHost.CREATOR,
                            MeetingTypeHost.ACCEPTED,
                            GoogleCredential.hasPendingReconnect(owner.id)
                    )
            );
        }
        return rows;
    }

    @GET
    @Path("/meeting-types/{id}")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance meetingTypeDetail(@PathParam("id") Long id) {
        // Read-only render: no @Transactional — a tx here would only pin a DB connection across the
        // detail-page render for zero benefit (issue #75). Reads run on the request-scoped session.
        requireType(id);
        return detailInstance(id);
    }

    /**
     * Per-meeting-type routing override for the CURRENT owner's own channels. {@code all} clears the
     * override (no link rows means inherit), {@code custom} pins exactly the submitted channels.
     * {@code requireType} is what keeps this per-host: one host can only ever name channels they own
     * on a type they own, so narrowing a co-hosted type never changes what a co-host receives.
     */
    @POST
    @Path("/meeting-types/{id}/notifications")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance saveNotificationRouting(
            @PathParam("id") Long id,
            @RestForm String mode,
            @RestForm List<Long> channelIds
    ) {
        // 404 unless this type belongs to the current owner
        requireType(id);
        List<Long> ownIds = NotificationChannel
            .forOwner(currentOwner.id())
            .stream()
            .map(c -> c.id)
            .toList();
        // A checkbox group with nothing ticked submits the field not at all, and RESTEasy binds that
        // absent field to an EMPTY list rather than null (pinned by ChannelOverrideTest's
        // customWithNoChannelIsRejected), so the empty-selection case reaches the guard below.
        // .distinct() because V32 carries UNIQUE (channel_id, meeting_type_id): a crafted
        // channelIds=7&channelIds=7 would otherwise persist the row twice, and the second INSERT
        // violating uq_ncmt rolls the transaction back into a 500 instead of a save.
        List<Long> keep =
                "custom".equals(mode) ? channelIds.stream().filter(ownIds::contains).distinct().toList() : List.of();
        if ("custom".equals(mode) && keep.isEmpty()) {
            // "No link rows" already means INHERIT, so an empty custom selection is not expressible
            // as a per-type mute -- reject it rather than silently turning it into "all".
            return detailInstance(id, m().adm_detail_notifications_need_one());
        }
        // Commit before the render (#75).
        QuarkusTransaction
            .requiringNew()
            .run(() -> NotificationChannelMeetingType.replaceLinks(id, ownIds, keep));
        return detailInstance(id, null, m().adm_detail_notifications_saved());
    }

    @POST
    @Path("/meeting-types/{id}/edit")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance editMeetingType(
            @PathParam("id") Long id,
            @RestForm String name,
            @RestForm String slug,
            @RestForm String description,
            @RestForm int durationMinutes,
            @RestForm @DefaultValue("0") int bufferBeforeMinutes,
            @RestForm @DefaultValue("0") int bufferAfterMinutes,
            @RestForm String secret,
            @RestForm int minNoticeMinutes,
            @RestForm int horizonDays,
            @RestForm String locationType,
            @RestForm String locationDetail,
            @RestForm String slotIntervalMinutes,
            @RestForm String requiresApproval,
            @RestForm @DefaultValue("REQUIRED") String nameMode,
            @RestForm @DefaultValue("OPTIONAL") String guestsMode,
            @RestForm String multiSlotMode,
            @RestForm String multiSlotMin,
            @RestForm String multiSlotMax,
            @RestForm String multiSlotExact,
            @RestForm String multiSlotSameDay,
            @RestForm String writeCalendar
    ) {
        // Load + mutate + flush in one tx that commits before the detail render (issue #75). Slug
        // guards run BEFORE any field is mutated, so a rejection rolls back an untouched entity and
        // renders the error page outside the tx.
        var staying = new AtomicLong();
        try {
            QuarkusTransaction.requiringNew().run(() -> {
                MeetingType t = requireType(id);
                String slugBase = Slugs.slugify((slug == null || slug.isBlank()) ? name : slug);
                String newSlug = Slugs.uniqueMeetingTypeSlug(currentOwner.id(), slugBase, id);
                assertNoOwnerSlugCollision(newSlug);
                meetingHosts.assertSlugFreeAcrossHosts(t, newSlug);
                t.name = name;
                t.slug = newSlug;
                staying.set(applyWriteCalendar(t, writeCalendar));
                applyEditableFields(
                        t,
                        description,
                        durationMinutes,
                        bufferBeforeMinutes,
                        bufferAfterMinutes,
                        secret,
                        minNoticeMinutes,
                        horizonDays,
                        locationType,
                        locationDetail,
                        slotIntervalMinutes,
                        requiresApproval,
                        nameMode,
                        guestsMode,
                        multiSlotMode,
                        multiSlotMin,
                        multiSlotMax,
                        multiSlotExact,
                        multiSlotSameDay
                );
            });
            // managed entity flushes on commit
        } catch (IllegalStateException e) {
            return detailInstance(id, localizedMessage(e));
        }
        return staying.get() > 0
                ? detailInstance(id, null, m().adm_detail_write_calendar_moved(staying.get()))
                : detailInstance(id);
    }

    /**
     * Replace-all save for a type's allowed-durations table (Task 10). Rows arrive as parallel
     * {@code d.duration}/{@code d.before}/{@code d.after} fields in document order, so index {@code
     * i} pairs across the three lists (see {@link MultivaluedMap}'s ordering guarantee). Delete-then-
     * reinsert is deliberate: the set is tiny, and it is what makes "clear a duration to remove that
     * length" fall out for free with no diffing path. A row for the type's own default is persisted
     * like any other and carries only its buffer overrides — the default's set membership comes from
     * {@link MeetingTypeDuration#allowedDurations}'s union, so clearing this row can never remove the
     * length (ADR-0003).
     */
    @POST
    @Path("/meeting-types/{id}/durations")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance saveDurations(@PathParam("id") Long id, MultivaluedMap<String, String> form) {
        QuarkusTransaction
            .requiringNew()
            .run(() -> {
                // owner-scoped; 404s for another owner's type
                MeetingType t = requireType(id);
                List<String> minutes = form.getOrDefault("d.duration", List.of());
                List<String> before = form.getOrDefault("d.before", List.of());
                List<String> after = form.getOrDefault("d.after", List.of());
                MeetingTypeDuration.delete("meetingTypeId = ?1", t.id);
                // The form renders one row per allowed length PLUS a blank spare (see durationRows/the
                // durations table), so typing an already-present length into the spare is an ordinary
                // user mistake, not a crafted request. Two rows sharing a duration would otherwise share
                // an @IdClass key and 500 the whole save on the Hibernate insert (calit-mjof twin). Skip a
                // repeat rather than persist it twice; the first occurrence wins, later ones are dropped.
                Set<Integer> seen = new HashSet<>();
                for (var i = 0; i < minutes.size(); i++) {
                    var value = parsePositive(minutes.get(i));
                    if (value == null) {
                        // a blank/invalid duration removes the row; that is how deletion is expressed
                        continue;
                    }
                    if (!seen.add(value)) {
                        // duplicate duration -- keep the first occurrence, drop the rest
                        continue;
                    }
                    MeetingTypeDuration d = new MeetingTypeDuration();
                    d.meetingTypeId = t.id;
                    d.durationMinutes = value;
                    d.bufferBeforeMinutes = parseNonNegative(at(before, i));
                    d.bufferAfterMinutes = parseNonNegative(at(after, i));
                    d.persist();
                }
                // The default length lives on the meeting type itself (ADR-0003) and is an implicit
                // member of the set, so moving it is an edit to `t`, not to a row. The radio carries the
                // row INDEX rather than a duration, which is what lets a length typed into the blank
                // spare be made default in the SAME save -- its value does not exist until this parse.
                var chosenRow = parseNonNegative(form.getFirst("defaultRow"));
                if (chosenRow != null && chosenRow < minutes.size()) {
                    var chosen = parsePositive(minutes.get(chosenRow));
                    if (chosen != null) {
                        // The previous default keeps its row, so moving the default never drops a length:
                        // it just stops being the one an invitee sees first.
                        t.durationMinutes = chosen;
                    }
                }
            });
        return detailInstance(id, null, m().adm_meetingTypeDetail_durations_saved());
    }

    private static String at(List<String> values, int i) {
        return i < values.size() ? values.get(i) : null;
    }

    /**
     * Null for blank or unparseable input, so a stray value never becomes a silent 0-minute meeting.
     */
    private static Integer parsePositive(String raw) {
        var v = parseNonNegative(raw);
        return (v == null || v <= 0) ? null : v;
    }

    private static Integer parseNonNegative(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            var v = Integer.parseInt(raw.trim());
            return v < 0 ? null : v;
        } catch (NumberFormatException _) {
            return null;
        }
    }

    /**
     * Applies a submitted {@code writeCalendar} field to {@code t}'s stored override (called INSIDE
     * the edit tx, before flush) and returns how many upcoming bookings stay behind on their old
     * calendar as a result. Returns {@code 0} when the field means "keep": an explicit {@link
     * WriteTargetResolver#KEEP}, or the field's outright absence.
     *
     * <p>A submission that omits the field entirely (a client that predates this feature, or any
     * POST not built from the rendered {@code <select>}) is treated the same as an explicit "keep"
     * -- only a real field value from the picker may clear or change the stored override, never its
     * absence.
     */
    private long applyWriteCalendar(MeetingType t, String writeCalendar) {
        if (writeCalendar == null || WriteTargetResolver.KEEP.equals(writeCalendar)) {
            return 0L;
        }
        var ref = requireOwnedCalendar(writeCalendar);
        var before = new CalendarRef(t.overrideAccountId, t.overrideRemoteCalendarId);
        t.overrideAccountId = ref == null ? null : ref.accountId();
        t.overrideRemoteCalendarId = ref == null ? null : ref.remoteCalendarId();
        var after = new CalendarRef(t.overrideAccountId, t.overrideRemoteCalendarId);
        if (before.equals(after)) {
            // The save re-submitted the calendar the type already wrote on. Older bookings may
            // still sit elsewhere, but nothing moved, so "they stay behind" would imply a move
            // that did not happen (calit-jk8y).
            return 0L;
        }
        // Clearing the override does not mean "no calendar": the type falls back to the write
        // target, so that is what the bookings left behind are compared against.
        return bookingsStayingBehind(t, ref != null ? ref : writeTargets.writeTargetRef(currentOwner.id()));
    }

    /**
     * Resolves a submitted username to an {@link AppUser} eligible to co-host {@code typeId}:
     * known, enabled, onboarded, not the creator, and not already a host (any status). Throws
     * {@link IllegalStateException} on any failure so the caller can render one uniform alert.
     */
    private AppUser resolveEligibleCohost(Long typeId, Long creatorOwnerId, String username) {
        AppUser candidate = (username == null || username.isBlank()) ? null : AppUser.findByUsername(username);
        if (!meetingHosts.eligibleCohost(typeId, creatorOwnerId, candidate)) {
            throw new IllegalStateException(m().adm_hosts_error_not_eligible());
        }
        return candidate;
    }

    @POST
    @Path("/meeting-types/{id}/hosts")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance addCohost(@PathParam("id") Long id, @RestForm String cohost) {
        try {
            QuarkusTransaction
                .requiringNew()
                .run(() -> {
                    MeetingType t = requireType(id);
                    AppUser candidate = resolveEligibleCohost(t.id, t.ownerId, cohost);
                    // cap / slug-collision -> IllegalStateException
                    meetingHosts.addCohost(t, candidate);
                });
        } catch (IllegalStateException e) {
            return detailInstance(id, localizedMessage(e));
        }
        return detailInstance(id);
    }

    /**
     * Removes a co-host. Task 18: when the co-host still has future (PENDING|CONFIRMED) group
     * bookings on this type, a plain POST (no {@code choice}) renders a keep-vs-cancel interstitial
     * instead of removing right away — {@code choice=keep} removes the host and leaves those
     * bookings as-is; {@code choice=cancel} cancels every one of them first (see {@link
     * BookingService#cancelFutureGroupBookingsForHost}), then removes the host. No future bookings
     * -> unchanged behavior: removed immediately. Reverts to single-host automatically once the
     * last co-host is gone (see {@link MeetingHosts#removeHost}).
     *
     * <p>Task 17 review fix: the CREATOR row must never be removable — the {@code _hostlist.html}
     * remove button is already hidden for the CREATOR row client-side, but a direct POST with the
     * owner's own id used to pass {@link #requireType} (the owner owns the type) and delete the
     * CREATOR row, silently dropping the owner out of {@link MeetingHosts#hostOwnerIds} and NPE-ing
     * every later booking. Checked here (localizable) before ever calling {@link
     * MeetingHosts#removeHost}, which also carries the same guard as defense-in-depth.
     */
    @POST
    @Path("/meeting-types/{id}/hosts/{cohostOwnerId}/remove")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance removeCohost(
            @PathParam("id") Long id,
            @PathParam("cohostOwnerId") Long cohostOwnerId,
            @QueryParam("choice") String choice
    ) {
        MeetingType t = requireType(id);
        try {
            if (cohostOwnerId.equals(t.ownerId)) {
                throw new IllegalStateException(m().adm_hosts_error_creator_immutable());
            }
            // No explicit choice yet: if the co-host still has future bookings, render the
            // keep-vs-cancel interstitial (read-only — no tx, no connection held across render).
            var cancel = "cancel".equals(choice);
            if (!cancel && !"keep".equals(choice)) {
                long futureCount = meetingHosts.countFutureBookings(t, cohostOwnerId);
                if (futureCount > 0) {
                    return removeHostConfirmInstance(t, cohostOwnerId, futureCount);
                }
            }
            // Removal (and optional cancellation) commit in one tx before the detail render (#75).
            QuarkusTransaction.requiringNew().run(() -> {
                if (cancel) {
                    bookingService.cancelFutureGroupBookingsForHost(t, cohostOwnerId);
                }
                meetingHosts.removeHost(t, cohostOwnerId);
            });
        } catch (IllegalStateException e) {
            return detailInstance(id, e.getMessage());
        }
        return detailInstance(id);
    }

    /**
     * Renders the Task 18 keep-vs-cancel interstitial for removing a co-host with future bookings.
     */
    private TemplateInstance removeHostConfirmInstance(MeetingType t, Long cohostOwnerId, long futureCount) {
        AppUser cohost = AppUser.findById(cohostOwnerId);
        return Templates.removeHostConfirm(
                t,
                cohostOwnerId,
                cohost != null ? cohost.username : "?",
                futureCount,
                pendingCount(),
                isAdmin(),
                m().adm_hosts_removeConfirm_title()
        );
    }

    @POST
    @Path("/meeting-types/{id}/booking-fields")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance addTypeField(
            @PathParam("id") Long id,
            @RestForm String label,
            @RestForm String fieldKey,
            @RestForm String type,
            @RestForm String required,
            @RestForm @DefaultValue("0") int position
    ) {
        QuarkusTransaction.requiringNew().run(() -> {
            requireType(id);
            BookingField f = new BookingField();
            f.ownerId = currentOwner.id();
            f.meetingTypeId = id;
            f.label = label;
            f.fieldKey = fieldKey;
            f.type = FieldType.valueOf(type);
            f.required = "on".equals(required);
            f.position = position;
            f.persist();
        });
        return detailInstance(id);
    }

    @POST
    @Path("/meeting-types/{id}/booking-fields/{fid}/delete")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance deleteTypeField(@PathParam("id") Long id, @PathParam("fid") Long fid) {
        QuarkusTransaction.requiringNew().run(() -> {
            requireType(id);
            BookingField f = BookingField.findById(fid);
            if (f != null && id.equals(f.meetingTypeId)) {
                BookingField.deleteById(fid);
            }
        });
        return detailInstance(id);
    }

    @POST
    @Path("/meeting-types/{id}/availability")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance addTypeRule(
            @PathParam("id") Long id,
            @RestForm String dayOfWeek,
            @RestForm String startTime,
            @RestForm String endTime
    ) {
        QuarkusTransaction.requiringNew().run(() -> {
            requireType(id);
            persistFrame(currentOwner.id(), id, dayOfWeek, startTime, endTime);
        });
        return detailInstance(id);
    }

    @POST
    @Path("/meeting-types/{id}/availability/bulk")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance saveTypeWeeklyRules(@PathParam("id") Long id, MultivaluedMap<String, String> form) {
        QuarkusTransaction
            .requiringNew()
            .run(() -> {
                // 404 a cross-owner type
                requireType(id);
                // Replace-all for this type's schedule only; global rules (meetingTypeId null) are untouched.
                AvailabilityRule.delete("ownerId = ?1 and meetingTypeId = ?2", currentOwner.id(), id);
                persistFrames(currentOwner.id(), id, form);
            });
        return detailInstance(id);
    }

    @POST
    @Path("/meeting-types/{id}/availability/{rid}/delete")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance deleteTypeRule(@PathParam("id") Long id, @PathParam("rid") Long rid) {
        QuarkusTransaction.requiringNew().run(() -> {
            requireType(id);
            AvailabilityRule r = AvailabilityRule.findById(rid);
            if (r != null && id.equals(r.meetingTypeId)) {
                AvailabilityRule.deleteById(rid);
            }
        });
        return detailInstance(id);
    }

    @POST
    @Path("/meeting-types/{id}/date-overrides")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance addTypeOverride(
            @PathParam("id") Long id,
            @RestForm String date,
            MultivaluedMap<String, String> form
    ) {
        QuarkusTransaction
            .requiringNew()
            .run(() -> {
                requireType(id);
                DateOverride o = new DateOverride();
                o.ownerId = currentOwner.id();
                o.meetingTypeId = id;
                o.overrideDate = LocalDate.parse(date);
                // need the generated id before persisting child windows
                o.persist();
                persistWindows(o.id, form);
            });
        return detailInstance(id);
    }

    @POST
    @Path("/meeting-types/{id}/date-overrides/{oid}/delete")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance deleteTypeOverride(@PathParam("id") Long id, @PathParam("oid") Long oid) {
        QuarkusTransaction.requiringNew().run(() -> {
            requireType(id);
            DateOverride o = DateOverride.findById(oid);
            if (o != null && id.equals(o.meetingTypeId)) {
                DateOverrideWindow.delete("dateOverrideId = ?1", oid);
                DateOverride.deleteById(oid);
            }
        });
        return detailInstance(id);
    }

    /**
     * This owner's availability rules — global defaults + per-type — ordered for display.
     */
    private List<AvailabilityRule> ownerRules() {
        return AvailabilityRule.list("ownerId = ?1 order by meetingTypeId nulls first, dayOfWeek", currentOwner.id());
    }

    /**
     * This owner's GLOBAL default rules only (meetingTypeId IS NULL), for the weekly grid.
     */
    private List<AvailabilityRule> globalRules() {
        return AvailabilityRule.list("ownerId = ?1 and meetingTypeId is null order by dayOfWeek", currentOwner.id());
    }

    /**
     * Group rules into the fixed seven-row weekly grid.
     */
    private static List<WeekRow> weekRows(List<AvailabilityRule> rules) {
        return WeekRow.fromRules(rules);
    }

    @GET
    @Path("/availability")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance availability() {
        return Templates.availability(
                ownerRules(),
                weekRows(globalRules()),
                MeetingType.listForOwner(currentOwner.id()),
                DayOfWeek.values(),
                pendingCount(),
                isAdmin(),
                m().adm_availability_title()
        );
    }

    @POST
    @Path("/availability")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance createRule(
            @RestForm String dayOfWeek,
            @RestForm String startTime,
            @RestForm String endTime,
            @RestForm String meetingTypeId
    ) {
        QuarkusTransaction
            .requiringNew()
            .run(() -> {
                // Blank meetingTypeId = this owner's GLOBAL default rule. A non-blank id must be owned.
                var typeId = (meetingTypeId == null || meetingTypeId.isBlank()) ? null : Long.valueOf(meetingTypeId);
                if (typeId != null) {
                    // 404 a cross-owner type
                    requireType(typeId);
                }
                // null typeId = global default
                persistFrame(currentOwner.id(), typeId, dayOfWeek, startTime, endTime);
            });
        return Templates.availability(
                ownerRules(),
                weekRows(globalRules()),
                MeetingType.listForOwner(currentOwner.id()),
                DayOfWeek.values(),
                pendingCount(),
                isAdmin(),
                m().adm_availability_title()
        );
    }

    @POST
    @Path("/availability/bulk")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance saveWeeklyRules(MultivaluedMap<String, String> form) {
        QuarkusTransaction
            .requiringNew()
            .run(() -> {
                // Replace-all for this owner's GLOBAL schedule: wipe the scope, re-insert posted frames.
                AvailabilityRule.delete("ownerId = ?1 and meetingTypeId is null", currentOwner.id());
                persistFrames(currentOwner.id(), null, form);
            });
        return Templates.availability(
                ownerRules(),
                weekRows(globalRules()),
                MeetingType.listForOwner(currentOwner.id()),
                DayOfWeek.values(),
                pendingCount(),
                isAdmin(),
                m().adm_availability_title()
        );
    }

    /**
     * Zip parallel frameDay[]/frameStart[]/frameEnd[] arrays into AvailabilityRule rows for one
     * scope (meetingTypeId null = global, non-null = per-type). Skips a frame whose start or end is
     * blank, whose end is not strictly after its start, or whose day/start/end cannot be parsed
     * (crafted/garbage input) — a single bad frame must never 500 the whole save.
     */
    static void persistFrames(Long ownerId, Long meetingTypeId, MultivaluedMap<String, String> form) {
        List<String> days = form.getOrDefault("frameDay", List.of());
        List<String> starts = form.getOrDefault("frameStart", List.of());
        List<String> ends = form.getOrDefault("frameEnd", List.of());
        for (var i = 0; i < days.size() && i < starts.size() && i < ends.size(); i++) {
            persistFrame(ownerId, meetingTypeId, days.get(i), starts.get(i), ends.get(i));
        }
    }

    /**
     * One frame of {@link #persistFrames}; also backs the single-rule endpoints. Blank, unparseable
     * (day, start or end) and zero-length/inverted frames are skipped, never stored and never a 500.
     */
    static void persistFrame(Long ownerId, Long meetingTypeId, String dayRaw, String startRaw, String endRaw) {
        if (dayRaw == null || startRaw == null || endRaw == null || startRaw.isBlank() || endRaw.isBlank()) {
            return;
        }
        DayOfWeek day;
        LocalTime start;
        LocalTime end;
        try {
            day = DayOfWeek.valueOf(dayRaw);
            start = LocalTime.parse(startRaw);
            end = LocalTime.parse(endRaw);
        } catch (DateTimeParseException | IllegalArgumentException _) {
            return;
        }
        if (!end.isAfter(start)) {
            return;
        }
        AvailabilityRule r = new AvailabilityRule();
        r.ownerId = ownerId;
        r.meetingTypeId = meetingTypeId;
        r.dayOfWeek = day;
        r.startTime = start;
        r.endTime = end;
        r.persist();
    }

    @POST
    @Path("/availability/{id}/delete")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance deleteRule(@PathParam("id") Long id) {
        QuarkusTransaction.requiringNew().run(() -> {
            AvailabilityRule r = AvailabilityRule.findById(id);
            if (r != null && currentOwner.id().equals(r.ownerId)) {
                AvailabilityRule.deleteById(id);
            }
        });
        return Templates.availability(
                ownerRules(),
                weekRows(globalRules()),
                MeetingType.listForOwner(currentOwner.id()),
                DayOfWeek.values(),
                pendingCount(),
                isAdmin(),
                m().adm_availability_title()
        );
    }

    @GET
    @Path("/settings")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance settings() {
        return settingsInstance(null, null);
    }

    @POST
    @Path("/settings")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance updateSettings(
            @RestForm String ownerName,
            @RestForm String ownerEmail,
            @RestForm String timezone,
            @RestForm String locale,
            @RestForm String ownerNotificationsEnabled,
            @RestForm String homeRedirectEnabled,
            @RestForm String timeFormat,
            @RestForm String bookingRetentionDays
    ) {
        String detailsError = MeSetupResource.ownerDetailsError(ownerName, ownerEmail, m());
        if (detailsError != null) {
            return settingsInstance(null, null, detailsError);
        }
        // Persist in its own tx that commits before the settings render (#75); return the (now
        // detached) row so the render below reads its committed field values with no connection held.
        OwnerSettings s = QuarkusTransaction
            .requiringNew()
            .call(() -> {
                OwnerSettings row = OwnerSettings.forOwner(currentOwner.id());
                if (row == null) {
                    row = new OwnerSettings();
                    row.ownerId = currentOwner.id();
                }
                row.ownerName = ownerName;
                row.ownerEmail = ownerEmail;
                // Mirror the locale guard below: the <select> can only submit a real zone id, but a
                // crafted POST must not park a value that DateTimeException-500s the owner's public
                // booking page and every booking on it (calit-4whp). The invariant lives on the entity
                // because the first-login wizard writes this column too.
                row.timezone = OwnerSettings.coerceZone(timezone);
                row.locale = AppLocales.isSupported(locale) ? locale : "en";
                row.timeFormat = timeFormat != null && OwnerSettings.HOUR_CYCLES.contains(timeFormat)
                        ? timeFormat
                        : "auto";
                // Unchecked checkbox sends no value → notifications OFF (owner opt-out).
                row.ownerNotificationsEnabled = "on".equals(ownerNotificationsEnabled);
                // Unchecked checkbox sends no value → the owner opted out of the / → /me redirect.
                row.homeRedirectEnabled = "on".equals(homeRedirectEnabled);
                row.bookingRetentionDays = parseRetentionDays(bookingRetentionDays);
                row.persist();
                return row;
            });
        // The locale filter already ran (before this handler) with the OLD value; refresh the
        // request-scoped locale so THIS response (title, {adm:} keys, language dropdown) is in the new language.
        activeLocale.set(AppLocales.pick(s.locale));
        return Templates.settings(
                s,
                reminderLeadMinutes,
                pendingCount(),
                OwnerSettings.zoneIds(),
                isAdmin(),
                m().adm_settings_title(),
                channelRows(),
                null,
                null,
                privacyConfig.bookingRetentionDays().orElse(null),
                null
        );
    }

    /**
     * Blank, zero, negative and unparseable all mean "no override" — fall back to the instance
     * default. Anything above {@link PrivacyConfig#MAX_RETENTION_DAYS} is clamped, not rejected —
     * see that constant for why an unclamped huge value can't reach the column.
     */
    private static Integer parseRetentionDays(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            var days = Integer.parseInt(raw.trim());
            if (days <= 0) {
                return null;
            }
            return Math.min(days, PrivacyConfig.MAX_RETENTION_DAYS);
        } catch (NumberFormatException _) {
            return null;
        }
    }

    /**
     * This owner's channel rows, timestamps formatted in their own timezone.
     */
    private List<ChannelRow> channelRows() {
        return channelAdmin.rows(currentOwner.id(), ownerZoneId());
    }

    /**
     * Re-render /me/settings with an optional channel error/notice.
     */
    private TemplateInstance settingsInstance(String channelError, String channelNotice) {
        return settingsInstance(channelError, channelNotice, null);
    }

    private TemplateInstance settingsInstance(String channelError, String channelNotice, String settingsError) {
        return Templates.settings(
                OwnerSettings.forOwner(currentOwner.id()),
                reminderLeadMinutes,
                pendingCount(),
                OwnerSettings.zoneIds(),
                isAdmin(),
                m().adm_settings_title(),
                channelRows(),
                channelError,
                channelNotice,
                privacyConfig.bookingRetentionDays().orElse(null),
                settingsError
        );
    }

    /**
     * Art. 15/20 for the owner: their whole subtree as one JSON file. Owner-scoped by {@code
     * currentOwner.id()} like every other /me query — never a parameter. {@link
     * PrivacyService#exportOwner} returns raw JSON text (R14); Quarkus's Jackson writer special-
     * cases {@link String} and writes it byte-for-byte, so this serves it verbatim.
     */
    @GET
    @Path("/export")
    @Produces(MediaType.APPLICATION_JSON)
    public Response export() {
        return Response
            .ok(privacy.exportOwner(currentOwner.id()))
            .header("Content-Disposition", "attachment; filename=\"calit-export.json\"")
            // personal data: never kept by a shared cache
            .header(
                    // personal data: never kept by a shared cache
                    "Cache-Control",
                    "no-store")
            .build();
    }

    @GET
    @Path("/settings/delete")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance deleteAccountConfirm() {
        return deleteAccountPage(null);
    }

    /**
     * Art. 17 for the owner. Re-authentication is deliberate: a session left open on a shared
     * machine must not be one click away from destroying an account. An OIDC- or Google-only
     * account has no password to re-enter, so it types its username instead — the same friction
     * without asking for a credential it does not have.
     */
    @POST
    @Path("/settings/delete")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public Response deleteAccount(@RestForm String confirmation) {
        AppUser me = AppUser.findById(currentOwner.id());
        var normalizedConfirmation = confirmation == null ? "" : confirmation;
        boolean ok = me.passwordHash != null
                ? passwordHasher.verify(confirmation, me.passwordHash)
                : me.username.equals(Usernames.normalize(normalizedConfirmation));
        if (!ok) {
            return Response.ok(deleteAccountPage(m().adm_delete_account_error_mismatch())).build();
        }
        try {
            privacy.deleteAccount(me.id);
        } catch (IllegalStateException _) {
            return Response.ok(deleteAccountPage(m().adm_delete_account_error_last_admin())).build();
        }
        audit.event(me.username, "delete-account", "user:" + me.id, null);
        // The session now points at a row that no longer exists; send the browser through logout
        // so the credential cookie is cleared rather than left dangling.
        return Response.seeOther(URI.create("/logout")).build();
    }

    private TemplateInstance deleteAccountPage(String error) {
        AppUser me = AppUser.findById(currentOwner.id());
        return Templates.deleteAccount(
                m().adm_delete_account_title(),
                pendingCount(),
                isAdmin(),
                me.passwordHash != null,
                me.username,
                error
        );
    }

    /**
     * Saves every submitted channel row. The three form fields repeat per row and are
     * index-aligned; a blank URL row is skipped, so the always-rendered empty row costs nothing.
     */
    @POST
    @Path("/settings/channels")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance saveChannels(MultivaluedMap<String, String> form) {
        try {
            channelAdmin.save(
                    currentOwner.id(),
                    form.getOrDefault("channelId", List.of()),
                    form.getOrDefault("channelLabel", List.of()),
                    form.getOrDefault("channelUrl", List.of()),
                    form.getOrDefault("channelDefault", List.of())
            );
        } catch (ChannelRejected e) {
            return settingsInstance(channelErrorMessage(e), null);
        }
        return settingsInstance(null, m().adm_settings_channels_saved());
    }

    @POST
    @Path("/settings/channels/{id}/delete")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance deleteChannel(@PathParam("id") Long id) {
        channelAdmin.delete(currentOwner.id(), id);
        return settingsInstance(null, null);
    }

    /**
     * Tests ONE row of the submitted channel form. The whole form posts here (the button carries a
     * {@code formaction}), and {@code testIndex} names the row, so the empty row and an edited-but-
     * unsaved URL can both be verified without being stored first.
     */
    @POST
    @Path("/settings/channels/test")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance testChannel(MultivaluedMap<String, String> form) {
        boolean ok;
        try {
            ok = channelAdmin.test(
                    currentOwner.id(),
                    form.getOrDefault("channelId", List.of()),
                    form.getOrDefault("channelUrl", List.of()),
                    testIndex(form),
                    activeLocale.current()
            );
        } catch (ChannelRejected e) {
            return settingsInstance(channelErrorMessage(e), null);
        }
        return ok
                ? settingsInstance(null, m().adm_settings_channels_test_ok())
                : settingsInstance(m().adm_settings_channels_test_failed(), null);
    }

    /**
     * The row the clicked Send test button named, or -1 so an absent/garbled value tests nothing.
     */
    private static int testIndex(MultivaluedMap<String, String> form) {
        try {
            return Integer.parseInt(form.getFirst("testIndex"));
        } catch (NumberFormatException | NullPointerException _) {
            return -1;
        }
    }

    /**
     * The channel URL a host pasted is never echoed back — only the policy's reason is.
     */
    private String channelErrorMessage(ChannelRejected e) {
        return switch (e.reason()) {
            case SCHEME_BLOCKED -> m().adm_settings_channels_scheme_blocked(e.scheme());
            case PRIVATE_TARGET -> m().adm_settings_channels_private_blocked();
            case INCOMPLETE -> m().adm_settings_channels_incomplete(e.scheme());
            default -> m().adm_settings_channels_invalid();
        };
    }

    @GET
    @Path("/booking-fields")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance bookingFields() {
        return Templates.bookingFields(
                BookingField.globalForOwner(currentOwner.id()),
                FieldType.values(),
                pendingCount(),
                isAdmin(),
                m().adm_bookingFields_title()
        );
    }

    @POST
    @Path("/booking-fields")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance createBookingField(
            @RestForm String label,
            @RestForm String fieldKey,
            @RestForm String type,
            @RestForm String required,
            @RestForm int position
    ) {
        QuarkusTransaction
            .requiringNew()
            .run(() -> {
                BookingField f = new BookingField();
                f.ownerId = currentOwner.id();
                f.label = label;
                f.fieldKey = fieldKey;
                f.type = FieldType.valueOf(type);
                // unchecked checkbox sends no value
                f.required = "on".equals(required);
                f.position = position;
                // standalone page manages this owner's global defaults
                f.meetingTypeId = null;
                f.persist();
            });
        return Templates.bookingFields(
                BookingField.globalForOwner(currentOwner.id()),
                FieldType.values(),
                pendingCount(),
                isAdmin(),
                m().adm_bookingFields_title()
        );
    }

    @POST
    @Path("/booking-fields/{id}/delete")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance deleteBookingField(@PathParam("id") Long id) {
        QuarkusTransaction.requiringNew().run(() -> {
            BookingField f = BookingField.findById(id);
            if (f != null && currentOwner.id().equals(f.ownerId)) {
                BookingField.deleteById(id);
            }
        });
        return Templates.bookingFields(
                BookingField.globalForOwner(currentOwner.id()),
                FieldType.values(),
                pendingCount(),
                isAdmin(),
                m().adm_bookingFields_title()
        );
    }

    /**
     * Renders /me/date-overrides for the current owner. Shared by the GET and by the create/delete
     * POSTs, which all re-render the same page.
     *
     * <p>GH #168: a host with many overrides could not find the ones that still matter, because the
     * page listed every override they had ever created in one flat list. Overrides are now split on
     * "today" in the OWNER's timezone (an override for today is still upcoming — it can still be
     * booked): upcoming soonest-first as normal cards, past most-recent-first inside a collapsed
     * section. Nothing is deleted or hidden from the DOM; the past ones just start folded.
     *
     * <p>One query, split in memory: the row count here is per-owner and small, and a single
     * ordered fetch also keeps {@link #withWindows} to one extra query for the whole page.
     * {@link DateOverride#windows} is @Transient (not cascade-mapped), so the list query leaves it
     * empty and {@link #withWindows} populates it.
     *
     * <p>{@code meetingTypeId} is a secondary sort key, not decoration: the unique index is on
     * {@code (owner_id, COALESCE(meeting_type_id,0), override_date)}, so a global override and a
     * per-type override are explicitly allowed to share a date. Without a tiebreaker, same-date
     * rows have no deterministic order and Postgres's sort is not stable, so those two cards could
     * swap places between page loads. {@link java.util.stream.Stream#sorted} and
     * {@link List#sort} are stable, so this order carries through the {@code past} list's
     * descending re-sort below.
     */
    private TemplateInstance dateOverridesInstance() {
        List<DateOverride> all = withWindows(DateOverride.list(
                "ownerId = ?1 order by overrideDate, meetingTypeId nulls first",
                currentOwner.id()
        ));
        var today = LocalDate.now(ownerZoneId());
        List<DateOverride> upcoming = all
            .stream()
            .filter(o -> !o.overrideDate.isBefore(today))
            .toList();
        List<DateOverride> past = all
            .stream()
            .filter(o -> o.overrideDate.isBefore(today))
            .sorted(Comparator
                .comparing((DateOverride o) -> o.overrideDate)
                .reversed())
            .toList();
        return Templates.dateOverrides(
                upcoming,
                past,
                MeetingType.listForOwner(currentOwner.id()),
                pendingCount(),
                isAdmin(),
                m().adm_dateOverrides_title()
        );
    }

    @GET
    @Path("/date-overrides")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance dateOverrides() {
        return dateOverridesInstance();
    }

    @POST
    @Path("/date-overrides")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance createOverride(
            @RestForm String date,
            @RestForm String meetingTypeId,
            MultivaluedMap<String, String> form
    ) {
        QuarkusTransaction
            .requiringNew()
            .run(() -> {
                // Blank meetingTypeId = this owner's GLOBAL override. A non-blank id must be owned.
                Long typeId;
                try {
                    typeId = (meetingTypeId == null || meetingTypeId.isBlank()) ? null : Long.valueOf(meetingTypeId);
                } catch (NumberFormatException _) {
                    // Crafted/garbage id — a clean 400, not a leaked 500 (no ExceptionMapper covers this).
                    throw new BadRequestException("Malformed meeting type id: " + meetingTypeId);
                }
                if (typeId != null) {
                    // 404 a cross-owner type
                    requireType(typeId);
                }
                DateOverride o = new DateOverride();
                o.ownerId = currentOwner.id();
                o.overrideDate = LocalDate.parse(date);
                // null = global override
                o.meetingTypeId = typeId;
                // need the generated id before persisting child windows
                o.persist();
                persistWindows(o.id, form);
            });
        return dateOverridesInstance();
    }

    @POST
    @Path("/date-overrides/{id}/delete")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance deleteOverride(@PathParam("id") Long id) {
        QuarkusTransaction.requiringNew().run(() -> {
            DateOverride o = DateOverride.findById(id);
            if (o != null && currentOwner.id().equals(o.ownerId)) {
                DateOverrideWindow.delete("dateOverrideId = ?1", id);
                DateOverride.deleteById(id);
            }
        });
        return dateOverridesInstance();
    }

    @GET
    @Path("/pending")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance pending() {
        List<Booking> pending = Booking.list(PENDING_BY_OWNER_QUERY, currentOwner.id(), BookingStatus.PENDING);
        return Templates.pending(pending, Layout.TZ_SCRIPT, isAdmin(), m().adm_pending_title(), ownerZone());
    }

    /**
     * Load a booking owned by the current owner, or 404.
     */
    private Booking requireOwnedBooking(Long id) {
        Booking b = Booking.findById(id);
        if (b == null || !currentOwner.id().equals(b.ownerId)) {
            throw new NotFoundException("No booking " + id);
        }
        return b;
    }

    @GET
    @Path("/bookings/{id}/manage")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance manageBooking(@PathParam("id") Long id) {
        return renderManage(requireOwnedBooking(id));
    }

    /**
     * Render the owner's Manage hub for a booking (shared by GET manage and POST edit-details).
     */
    private TemplateInstance renderManage(Booking b) {
        return renderManage(b, null, null, null);
    }

    /**
     * Non-null {@code detailsError} = a refused edit: shown above the form, with what the owner typed kept.
     */
    private TemplateInstance renderManage(Booking b, String detailsError, String titleValue, String descriptionValue) {
        MeetingType type = MeetingType.findById(b.meetingTypeId);
        ZoneId zone = ZoneId.of(OwnerSettings.forOwner(type.ownerId).timezone);
        String current = b.startUtc
            .atZone(zone)
            .format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy 'at' HH:mm (z)"));
        String guestsCsv =
                BookingGuest
            .activeForBooking(b.id)
            .stream()
            .map(g -> g.email)
            .collect(Collectors.joining(","));
        return Templates
            .manageBooking(
                    b,
                    current,
                    b.startUtc.toString(),
                    // Reschedule freezes the booked length (no picker on this page): the re-check at
                    // POST /me/bookings/{id}/reschedule runs at BookingService.lengthOf(b), so the grid
                    // must be drawn at that same length, not the type's default (calit-mjof).
                    daySlots(type, BookingService.lengthOf(b)),
                    guestsCsv,
                    pendingCount(),
                    isAdmin(),
                    Layout.tzBar(appMsgs.forLocale(activeLocale.current())),
                    Layout.TZ_SCRIPT,
                    Layout.CALENDAR_SCRIPT,
                    m().adm_dashboard_h2(),
                    Objects
                        // raw override (empty when none) — never the effective value
                        .requireNonNullElse(titleValue, Objects.requireNonNullElse(b.title, "")),
                    Objects.requireNonNullElse(descriptionValue, Objects.requireNonNullElse(b.description, "")),
                    // placeholder = default name
                    type.name,
                    type.description == null ? "" : type.description,
                    type.hidesGuests(),
                    detailsError,
                    b.setId == null ? 0 : bookingService.cancellableOfSet(b.setId, type.ownerId).size()
            );
    }

    @POST
    @Path("/bookings/{id}/reschedule")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance ownerReschedule(@PathParam("id") Long id, @RestForm String startUtc) {
        Booking b = requireOwnedBooking(id);
        // Time only -- guests untouched (null). Host edits guests via /me/bookings/{id}/edit-details.
        // initiatorOwnerId = this acting host: for a multi-host GROUP booking, spares their own row
        // instead of resetting every host back to PENDING (see reschedule's javadoc).
        bookingService.reschedule(b.manageToken, Instant.parse(startUtc), null, true, currentOwner.id());
        // re-render /me; rescheduled booking reflects its new time (stays confirmed -- an
        return dashboard();
        // owner-initiated reschedule never reverts an approval booking to pending, see reschedule's javadoc)
    }

    @POST
    @Path("/bookings/{id}/cancel")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance ownerCancel(@PathParam("id") Long id) {
        Booking b = requireOwnedBooking(id);
        // host-initiated; keyed by the booking's own token
        bookingService.cancel(b.manageToken, true);
        // re-render /me; the cancelled booking drops off the upcoming list
        return dashboard();
    }

    @POST
    @Path("/bookings/{id}/cancel-all")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance ownerCancelAll(@PathParam("id") Long id) {
        Booking b = requireOwnedBooking(id);
        // host-initiated "Cancel all" for the booking's set; keyed by its own token like ownerCancel
        bookingService.cancelSet(b.manageToken, true);
        return dashboard();
    }

    @POST
    @Path("/bookings/{id}/edit-details")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance ownerEditDetails(
            @PathParam("id") Long id,
            @RestForm String title,
            @RestForm String description,
            MultivaluedMap<String, String> form
    ) {
        // owner-scoped
        Booking b = requireOwnedBooking(id);
        // Update + re-read the committed state inside ONE tx, then render OUTSIDE it (#75): the
        // reload happens in the same persistence context as updateDetails (so it never serves the
        // pre-update L1-cached entity), and the tx commits — releasing the DB connection — before
        // renderManage runs its slot computation. The returned Booking is detached but fully loaded.
        Booking reloaded;
        try {
            reloaded = QuarkusTransaction
                .requiringNew()
                .call(() -> {
                    // host-initiated
                    bookingService.updateDetails(b.manageToken, title, description, parseGuests(form), true);
                    return requireOwnedBooking(id);
                });
        } catch (BookingValidationException e) {
            return renderManage(
                    b,
                    PublicResource.localized(e, appMsgs.forLocale(activeLocale.current())),
                    title,
                    description
            );
        }
        // back to the hub
        return renderManage(reloaded);
    }

    // ponytail: an 8-line CSV splitter duplicated from PublicResource; not worth a shared util.
    private static List<String> parseGuests(MultivaluedMap<String, String> form) {
        String raw = form.getFirst("guests");
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return Arrays
            .stream(raw.split("[,\\s]+"))
            .map(String::trim)
            .filter(s -> !s.isBlank())
            .toList();
    }

    @POST
    @Path("/bookings/{id}/approve")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance approveBooking(@PathParam("id") Long id) {
        requireOwnedBooking(id);
        // PENDING→CONFIRMED (+ Mirror event if a calendar is connected)
        bookingService.approve(id);
        List<Booking> pending = Booking.list(PENDING_BY_OWNER_QUERY, currentOwner.id(), BookingStatus.PENDING);
        return Templates.pending(pending, Layout.TZ_SCRIPT, isAdmin(), m().adm_pending_title(), ownerZone());
    }

    @POST
    @Path("/bookings/{id}/decline")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance declineBooking(@PathParam("id") Long id) {
        requireOwnedBooking(id);
        // PENDING→DECLINED
        bookingService.decline(id);
        List<Booking> pending = Booking.list(PENDING_BY_OWNER_QUERY, currentOwner.id(), BookingStatus.PENDING);
        return Templates.pending(pending, Layout.TZ_SCRIPT, isAdmin(), m().adm_pending_title(), ownerZone());
    }

    @GET
    @Path("/bookings/{id}/approve")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance approveFromEmail(@PathParam("id") Long id, @QueryParam("t") String token) {
        return actFromEmail(id, token, true);
    }

    @GET
    @Path("/bookings/{id}/decline")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance declineFromEmail(@PathParam("id") Long id, @QueryParam("t") String token) {
        return actFromEmail(id, token, false);
    }

    /**
     * Authenticated one-click approve/decline from the owner's email. Owner-scoped via
     * {@link #requireOwnedBooking} (404 if not theirs); the {@code token} query param is the CSRF
     * nonce (GET is not guarded by quarkus-rest-csrf) and must equal {@code approvalToken} (404 on
     * mismatch, no info leak). Acts only while the decision is open, else renders the "already handled" result.
     */
    private TemplateInstance actFromEmail(Long id, String token, boolean approve) {
        Booking b = requireOwnedBooking(id);
        if (token == null || !token.equals(b.approvalToken)) {
            throw new NotFoundException("No booking " + id);
        }
        String h1;
        String desc;
        // a set row acts while this Host still has a PENDING row in the set, even if this row was cancelled
        if (!bookingService.decisionOpen(b)) {
            h1 = m().adm_approve_gone_h1();
            desc = m().adm_approve_gone_desc();
        } else if (approve) {
            // PENDING -> CONFIRMED (+ Mirror event if a calendar is connected)
            bookingService.approve(id);
            h1 = m().adm_approve_approved_h1();
            desc = m().adm_approve_approved_desc();
        } else {
            // PENDING -> DECLINED (frees the slot)
            bookingService.decline(id);
            h1 = m().adm_approve_declined_h1();
            desc = m().adm_approve_declined_desc();
        }
        return Templates.approvalResult(pendingCount(), isAdmin(), m().adm_approve_result_title(), h1, desc);
    }
}
