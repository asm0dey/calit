package site.asm0dey.calit.web;

import module java.base;
import io.quarkus.qute.CheckedTemplate;
import io.quarkus.qute.TemplateInstance;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import org.jboss.resteasy.reactive.RestForm;
import org.jboss.resteasy.reactive.RestQuery;
import site.asm0dey.calit.availability.TimeSlot;
import site.asm0dey.calit.booking.*;
import site.asm0dey.calit.domain.BookingField;
import site.asm0dey.calit.domain.MeetingType;
import site.asm0dey.calit.domain.MeetingTypeDuration;
import site.asm0dey.calit.domain.OwnerSettings;
import site.asm0dey.calit.email.EmailService;
import site.asm0dey.calit.email.MailHealth;
import site.asm0dey.calit.calendar.CalendarPort;
import site.asm0dey.calit.calendar.WriteTargetResolver;
import site.asm0dey.calit.calendar.CalendarUnavailableException;
import site.asm0dey.calit.calendar.CalendarProvider;
import site.asm0dey.calit.calendar.MirrorProvider;
import site.asm0dey.calit.i18n.ActiveLocale;
import site.asm0dey.calit.i18n.AppMessageResolver;
import site.asm0dey.calit.i18n.AppMessages;
import site.asm0dey.calit.privacy.ErasureReport;
import site.asm0dey.calit.privacy.PrivacyConfig;
import site.asm0dey.calit.privacy.PrivacyService;
import site.asm0dey.calit.user.AppUser;
import site.asm0dey.calit.user.CurrentOwner;
import site.asm0dey.calit.user.Usernames;

@Path("/")
public class PublicResource {
    private static final String INVITE_PARAM = "invite";

    @CheckedTemplate
    // S107: Qute @CheckedTemplate signatures pass one arg per template variable; param count is inherent.
    @SuppressWarnings("java:S107")
    public static class Templates {
        public static native TemplateInstance index(String title, boolean authenticated, String username, OgCard og);

        public static native TemplateInstance landing(
                String title,
                List<LandingType> types,
                String user,
                String ownerName,
                OgCard og
        );

        public static native TemplateInstance book(
                String title,
                String user,
                MeetingType type,
                List<DaySlots> days,
                List<BookingField> fields,
                DurationChoice duration,
                String error,
                Chrome chrome,
                Captcha captcha,
                boolean meetLink,
                String ownerName,
                String initialGuests,
                OgCard og,
                BookLinks links,
                SetPicker picker
        );

        public static native TemplateInstance inviteInvalid(String title);

        public static native TemplateInstance setConfirmation(
                String title,
                List<SetRow> rows,
                MeetingType type,
                String meetingName,
                String ownerName,
                boolean pending,
                String tzBar,
                String tzScript,
                boolean mailUndelivered,
                boolean googleConnected
        );

        public static native TemplateInstance confirmation(
                String title,
                Booking booking,
                MeetingType type,
                String meetingName,
                boolean pending,
                String location,
                String whenLabel,
                String startUtcIso,
                String tzBar,
                String tzScript,
                boolean mailUndelivered,
                boolean googleConnected
        );

        public static native TemplateInstance manage(
                String title,
                Booking booking,
                String currentLabel,
                String currentUtcIso,
                List<DaySlots> days,
                String tzBar,
                String tzScript,
                String calScript,
                String initialGuests,
                String titleValue,
                String descriptionValue,
                String titlePlaceholder,
                String descPlaceholder,
                boolean hostInactive,
                boolean guestsHidden,
                boolean erasureEnabled,
                String contactEmail,
                String detailsError,
                List<SetSibling> siblings,
                int cancelAllCount
        );

        public static native TemplateInstance guestDeclineConfirm(
                String title,
                Booking booking,
                MeetingType type,
                String guestEmail,
                String guestDeclineToken,
                String tzScript
        );

        public static native TemplateInstance guestDeclined(String title);

        public static native TemplateInstance cancelConfirm(
                String title,
                Booking booking,
                MeetingType type,
                String meetingName,
                String tzScript
        );

        public static native TemplateInstance cancelled(String title, boolean nothingLeft);

        public static native TemplateInstance eraseConfirm(
                String title,
                Booking booking,
                MeetingType type,
                String meetingName,
                boolean upcoming,
                String tzScript,
                Integer erasureWindowDays
        );

        public static native TemplateInstance erased(
                String title,
                ErasureReport report,
                String contactEmail,
                Integer erasureWindowDays
        );

        public static native TemplateInstance notReady(String title);

        public static native TemplateInstance unavailable(String title);

        /**
         * Alias resolves to a multi-host type that isn't fully bookable yet (a co-host hasn't accepted).
         */
        public static native TemplateInstance hostPending(String title);
    }

    final BookingService bookingService;
    final MeetingHosts meetingHosts;
    final CurrentOwner currentOwner;
    final ActiveLocale activeLocale;
    final AppMessageResolver messages;
    final CalendarPort calendarPort;
    final MailHealth mailHealth;
    final EmailService emailService;
    // Root landing is public; with proactive auth this is the anonymous identity when logged out,
    // or the logged-in user's identity (so the landing can show Logout/Settings instead of Sign in).
    final SecurityIdentity identity;
    final CaptchaProviderConfig captchaProviderConfig;
    final OgCards ogCards;
    final PrivacyService privacy;
    final PrivacyConfig privacyConfig;
    final SiteInfo siteInfo;
    final WriteTargetResolver writeTargets;
    final BookingInviteService invites;

    @Inject
    public PublicResource(
            BookingService bookingService,
            MeetingHosts meetingHosts,
            CurrentOwner currentOwner,
            ActiveLocale activeLocale,
            AppMessageResolver messages,
            CalendarPort calendarPort,
            SecurityIdentity identity,
            CaptchaProviderConfig captchaProviderConfig,
            OgCards ogCards,
            MailHealth mailHealth,
            EmailService emailService,
            PrivacyService privacy,
            PrivacyConfig privacyConfig,
            SiteInfo siteInfo,
            WriteTargetResolver writeTargets,
            BookingInviteService invites
    ) {
        this.invites = invites;
        this.writeTargets = writeTargets;
        this.bookingService = bookingService;
        this.meetingHosts = meetingHosts;
        this.currentOwner = currentOwner;
        this.activeLocale = activeLocale;
        this.messages = messages;
        this.calendarPort = calendarPort;
        this.identity = identity;
        this.captchaProviderConfig = captchaProviderConfig;
        this.ogCards = ogCards;
        this.mailHealth = mailHealth;
        this.emailService = emailService;
        this.privacy = privacy;
        this.privacyConfig = privacyConfig;
        this.siteInfo = siteInfo;
    }

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter LONG_WHEN = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy 'at' HH:mm (z)");

    /**
     * One selectable slot: human label + the UTC instant string used as the form value.
     */
    public record SlotView(String label, String startUtc) {}

    /**
     * One day's worth of selectable slots: ISO date (for the JS calendar), a human label, and the slots.
     */
    public record DaySlots(String isoDate, String label, List<SlotView> slots) {}

    /**
     * One landing-page entry: the type plus the URL it should be booked at. Own types book at
     * `/{user}/{slug}`; co-hosted types book at the CANONICAL `/{creatorUsername}/{slug}` so every
     * host's landing links to the same, single booking URL.
     */
    public record LandingType(MeetingType type, String bookUrl, List<Integer> durations) {}

    /**
     * The page furniture every booking-page render passes identically: timezone bar + its scripts.
     */
    public record Chrome(String tzBar, String tzScript, String calScript) {}

    /**
     * Captcha wiring for the booking form; siteKey is public and rendered into the page.
     */
    public record Captcha(String provider, String siteKey) {}

    /**
     * Where the booking page posts and how its duration picker links: {@code durationPrefix} is
     * completed with the chosen length. The slug page and the invite page differ only in these.
     */
    public record BookLinks(String action, String durationPrefix, String invite) {
        /**
         * Step 1's GET form target: {@code action} without its query; the invite rides as a hidden input.
         */
        public String pickAction() {
            int q = action.indexOf('?');
            return q < 0 ? action : action.substring(0, q);
        }
    }

    /**
     * Step 1 of a multi-slot meeting type (null when multi-slot is off). {@code blockedBySlot} is keyed by
     * {@link SlotView#startUtc()} at the rendered duration; {@code rows} are the picks as the rail lists them;
     * {@code statusByCount} / {@code continueByCount} hold the rail sentence and button label for 0..max picks.
     * {@code details} renders step 2 (the details form) instead of the slot grid; {@code dropped} are the
     * picks step 1's error alert names as gone.
     */
    public record SetPicker(
            int min,
            int max,
            List<SlotPick> picks,
            Map<String, SetRules.Blocked> blockedBySlot,
            List<PickRow> rows,
            Set<String> pickedDates,
            Map<String, Set<SetRules.Blocked>> blocksByDay,
            List<String> statusByCount,
            List<String> continueByCount,
            String lengthsLine,
            String rulesLine,
            boolean sameDay,
            boolean details,
            List<DroppedTime> dropped
    ) {
        public boolean checked(String startUtc, int minutes) {
            return picks
                .stream()
                .anyMatch(p -> p.minutes() == minutes && p.startUtc().toString().equals(startUtc));
        }

        public boolean disabled(String startUtc) {
            return blockedBySlot.getOrDefault(startUtc, SetRules.Blocked.NONE) != SetRules.Blocked.NONE;
        }

        /**
         * The length of a pick starting at {@code startUtc} at another duration than {@code chosen}, else null.
         */
        public Integer otherLength(String startUtc, int chosen) {
            return picks
                .stream()
                .filter(p -> p.minutes() != chosen && p.startUtc().toString().equals(startUtc))
                .map(SlotPick::minutes)
                .findFirst()
                .orElse(null);
        }

        public boolean pickedOn(String isoDate) {
            return pickedDates.contains(isoDate);
        }

        /**
         * Whether the day shows the reason line for {@code blocked} (a {@link SetRules.Blocked} name).
         */
        public boolean shows(String isoDate, String blocked) {
            return blocksByDay.getOrDefault(isoDate, Set.of()).contains(SetRules.Blocked.valueOf(blocked));
        }

        public boolean belowMin() {
            return picks.size() < min;
        }

        public String status() {
            return statusByCount.get(Math.min(picks.size(), max));
        }

        public String continueLabel() {
            return continueByCount.get(Math.min(picks.size(), max));
        }
    }

    /**
     * A pick the error alert names as gone: its instant (relabelled client-side) and the owner-zone fallback.
     */
    public record DroppedTime(String startUtc, String label) {}

    /**
     * One pick in the rail; {@code hidden} when no rendered checkbox carries it (another length, or gone).
     */
    public record PickRow(String value, String startUtc, String label, int minutes, boolean hidden, String isoDate) {}

    /**
     * The lengths this type offers and the one currently rendered.
     */
    public record DurationChoice(int chosen, List<Integer> allowed) {
        /**
         * Only a type offering more than one length shows a picker.
         */
        public boolean multiple() {
            return allowed.size() > 1;
        }
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public Response index() {
        // Root is the instance entrance -- NOT any owner's landing. A signed-in visitor goes to
        // their dashboard unless they opted out; the product page keeps its own URL at /calit.
        // Null-principal guard mirrors MeOwnerFilter's defence-in-depth shape: a non-anonymous
        // identity with no principal falls through to the product page instead of 500-ing /.
        if (!identity.isAnonymous()
                && identity.getPrincipal() != null
                && homeRedirectEnabled(identity.getPrincipal().getName())) {
            return Response
                .seeOther(URI.create("/me"))
                // per-identity: never cached and replayed
                .header(
                        // per-identity: never cached and replayed
                        HttpHeaders.CACHE_CONTROL,
                        "no-store")
                .build();
        }
        return productPageResponse();
    }

    /**
     * False when the user opted out -- and also when they have no settings row yet, which fails
     * toward today's behaviour rather than bouncing someone mid-bootstrap.
     *
     * <p>Caveat: {@link site.asm0dey.calit.user.EnabledUserAugmentor#augment} deliberately leaves
     * the transient OIDC authorization-code-flow identity non-anonymous with an IdP-subject
     * principal that is NOT a calit username (that identity only ever reaches /api/oidc/login,
     * which bridges to an enabled-checked form-auth session). If that principal were ever fed to
     * this method, the username subquery below would not match it against a real account, so this
     * stays bounded: the only observable is either no redirect (no row -> false), or
     * -- in the unlikely case the subject collides with a real username -- a 303 to /me, which
     * re-authorizes independently on the follow-up request and rejects an identity that isn't a
     * valid form-auth session. Not a leak; no short-circuit needed here.
     */
    private boolean homeRedirectEnabled(String username) {
        // One query, not two. Resolving the account and then reading its settings row cost a round
        // trip each on the instance's front door, on top of the app_user read EnabledUserAugmentor
        // already does for every authenticated request. The subquery keeps the join in the database.
        // Normalizing here matches AppUser.findByUsername, which is how the column is written.
        // The subquery lives here rather than on OwnerSettings because domain/ deliberately imports
        // nothing from user/.
        OwnerSettings s = OwnerSettings
            .find("ownerId in (select u.id from AppUser u where u.username = ?1)", Usernames.normalize(username))
            .firstResult();
        return s != null && s.homeRedirectEnabled;
    }

    @GET
    @Path("/calit")
    @Produces(MediaType.TEXT_HTML)
    public Response productPage() {
        // The product page's permanent home, and the escape hatch for a signed-in user whose /
        // now goes to /me. Never redirects. "calit" is already in Usernames.RESERVED, so this
        // literal path can never shadow a real user's /{username} landing.
        return productPageResponse();
    }

    /**
     * The marketing/product page, served identically at / and /calit. Auth-aware: a logged-in
     * visitor sees Settings/Log out and their dashboard, not "Sign in" -- which is exactly why the
     * response must never be stored by a shared cache.
     */
    private Response productPageResponse() {
        var m = messages.forLocale(activeLocale.current());
        var authenticated = !identity.isAnonymous();
        String username = authenticated ? identity.getPrincipal().getName() : null;
        return Response
            .ok(Templates.index(m.pub_index_title(), authenticated, username, ogCards.product("/")))
            .header(HttpHeaders.CACHE_CONTROL, "private")
            .build();
    }

    @GET
    @Path("/{user}")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance userLanding(
            @PathParam("user") String user,
            @RestQuery String duration,
            @Context UriInfo uriInfo
    ) {
        var m = messages.forLocale(activeLocale.current());
        AppUser owner = resolveOwner(user);
        if (hasInvite(uriInfo)) {
            var q = uriInfo.getQueryParameters();
            return invitePage(
                    user,
                    owner,
                    q.getFirst(INVITE_PARAM),
                    duration,
                    q.get("pick"),
                    q.getFirst("remove"),
                    q.getFirst("step"),
                    m
            );
        }
        OwnerSettings settings = OwnerSettings.forOwner(owner.id);
        if (settings == null) {
            return Templates.notReady(m.pub_not_ready_title());
        }
        // listPublicIncludingCohosted(ownerId) = that owner's own active && !secret types PLUS
        // multi-host types where they are an ACCEPTED co-host. Co-hosted entries link to the
        // canonical /{creatorUsername}/{slug} — every host's landing points at the same URL.
        // A multi-host candidate is filtered out here (domain layer can't reach MeetingHosts,
        // a CDI bean, without bad layering) unless meetingHosts.bookable(t) — i.e. EVERY host row
        // is ACCEPTED and enabled, not just the viewer's own row. Applies to the owner's own
        // multi-host types too: a creator's not-yet-fully-accepted type is hidden from their own
        // landing as well.
        List<MeetingType> candidates = MeetingType.listPublicIncludingCohosted(owner.id);
        // Batch the multi-host bookability check: one host query + one user query for the whole
        // set, instead of isMultiHost() + bookable() (forType + findById per host) per type.
        Set<Long> bookableIds = meetingHosts.bookableTypeIds(candidates);
        List<MeetingType> bookableTypes = candidates
            .stream()
            .filter(t -> bookableIds.contains(t.id))
            .toList();
        // Batch allowedDurations the same way: one query for every bookable type's configured rows
        // instead of one SELECT per type inside the map below (this is the exact per-type fan-out
        // bookableTypeIds above exists to collapse -- see its javadoc).
        Map<Long, List<Integer>> durationsByType = allowedDurationsByType(bookableTypes);
        List<LandingType> types = bookableTypes
            .stream()
            .map(t -> new LandingType(t, "/" + bookUsernameFor(t, owner) + "/" + t.slug, durationsByType.get(t.id)))
            .toList();
        return Templates.landing(
                m.pub_user_title(),
                types,
                owner.username,
                settings.ownerName,
                ogCards.owner(owner.username, settings.ownerName)
        );
    }

    @GET
    @Path("/{user}/{slug}")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance book(
            @PathParam("user") String user,
            @PathParam("slug") String slug,
            @RestQuery String duration,
            @RestQuery List<String> pick,
            @RestQuery String remove,
            @RestQuery String step
    ) {
        var m = messages.forLocale(activeLocale.current());
        BookingTarget target = resolveBookingTarget(user, slug, m);
        if (target.earlyExit() != null) {
            return target.earlyExit();
        }
        MeetingType type = target.type();
        DurationChoice durationChoice = resolveDuration(type, duration);
        var base = "/" + target.urlUser().username + "/" + type.slug;
        return renderBook(
                m,
                target,
                durationChoice,
                new BookLinks(base, base + "?duration=", null),
                ogCards.meetingType(user, type, target.settings().ownerName),
                pick,
                remove,
                step
        );
    }

    /**
     * {@code GET /{user}?invite=}: the booking page for one single-use invite. Reuses the slug
     * route's resolution (inactive 404, notReady, hostPending) but never names the slug and
     * carries no social card. An invite that is blank, unknown, used, expired or another owner's
     * renders the invalid page.
     */
    // S107: the invite page forwards the step-1 query (picks, remove) alongside the invite itself.
    @SuppressWarnings("java:S107")
    private TemplateInstance invitePage(
            String user,
            AppUser owner,
            String invite,
            String duration,
            List<String> pick,
            String remove,
            String step,
            AppMessages m
    ) {
        var found = invites.find(owner.id, invite, Instant.now());
        MeetingType invited = found == null ? null : MeetingType.findById(found.meetingTypeId);
        if (invited == null) {
            return Templates.inviteInvalid(m.pub_invite_invalid_title());
        }
        BookingTarget target = resolveBookingTarget(user, invited.slug, m);
        if (target.earlyExit() != null) {
            return target.earlyExit();
        }
        return renderBook(
                m,
                target,
                resolveDuration(target.type(), duration),
                inviteLinks(owner.username, invite),
                null,
                pick,
                remove,
                step
        );
    }

    /**
     * Whether {@code ?invite} is present at all: a bare {@code ?invite=} binds to null through
     * {@code @RestQuery} but must still show the invalid page, not the landing.
     */
    private static boolean hasInvite(UriInfo uriInfo) {
        return uriInfo.getQueryParameters().containsKey(INVITE_PARAM);
    }

    private static BookLinks inviteLinks(String username, String invite) {
        var base = "/" + username + "?invite=" + invite;
        return new BookLinks(base, base + "&duration=", invite);
    }

    /**
     * Slots for {@code durationChoice} plus the form furniture, rendered as the booking page.
     * Fail-closed: a calendar that can't be read gets the "unavailable" page instead of slots.
     */
    // S107: step 1's query (picks, remove, step) rides alongside the page furniture.
    @SuppressWarnings("java:S107")
    private TemplateInstance renderBook(
            AppMessages m,
            BookingTarget target,
            DurationChoice durationChoice,
            BookLinks links,
            OgCard og,
            List<String> pick,
            String remove,
            String step
    ) {
        if ("details".equals(step) && target.type().isMultiSlot()) {
            return detailsStep(m, target, durationChoice, links, og, pick);
        }
        List<DaySlots> byDate;
        try {
            byDate = daySlots(target.type(), durationChoice.chosen());
        } catch (CalendarUnavailableException e) {
            // Fail-closed: a busy calendar of the owner can't be read, so we cannot safely offer slots.
            return Templates.unavailable(m.pub_unavailable_title());
        }
        return bookTemplate(m, target, durationChoice, byDate, null, links, og, pick, remove, false, List.of());
    }

    /**
     * {@code ?step=details}: step 2 when the picks make a bookable set, else step 1 again with the reason.
     * Picks no longer offered (taken, or a length the type dropped) are removed and named.
     */
    private TemplateInstance detailsStep(
            AppMessages m,
            BookingTarget target,
            DurationChoice durationChoice,
            BookLinks links,
            OgCard og,
            List<String> pick
    ) {
        MeetingType type = target.type();
        List<SlotPick> picks;
        try {
            picks = SlotPick.parseAll(pick);
        } catch (BookingValidationException _) {
            // Step 1 reports unreadable picks itself.
            return renderBook(m, target, durationChoice, links, og, pick, null, null);
        }
        List<SlotPick> offered;
        try {
            offered = stillOffered(type, picks);
        } catch (CalendarUnavailableException _) {
            return Templates.unavailable(m.pub_unavailable_title());
        }
        if (offered.size() < picks.size()) {
            return droppedStep(m, target, durationChoice, links, og, picks, offered);
        }
        String invalid = setRuleError(m, type, picks);
        return setStep(m, target, durationChoice, links, og, picks, invalid, invalid == null);
    }

    /**
     * Step 1 ({@code details} false) or step 2 of a multi-slot type with these picks and an optional error.
     */
    // S107: the page furniture plus the picks, the error and the step.
    @SuppressWarnings("java:S107")
    private TemplateInstance setStep(
            AppMessages m,
            BookingTarget target,
            DurationChoice durationChoice,
            BookLinks links,
            OgCard og,
            List<SlotPick> picks,
            String error,
            boolean details,
            List<DroppedTime> dropped
    ) {
        List<DaySlots> byDate;
        try {
            byDate = details ? List.of() : daySlots(target.type(), durationChoice.chosen());
        } catch (CalendarUnavailableException _) {
            return Templates.unavailable(m.pub_unavailable_title());
        }
        List<String> values = picks.stream().map(SlotPick::value).toList();
        return bookTemplate(m, target, durationChoice, byDate, error, links, og, values, null, details, dropped);
    }

    // S107: the page furniture plus the picks, the error and the step.
    @SuppressWarnings("java:S107")
    private TemplateInstance setStep(
            AppMessages m,
            BookingTarget target,
            DurationChoice durationChoice,
            BookLinks links,
            OgCard og,
            List<SlotPick> picks,
            String error,
            boolean details
    ) {
        return setStep(m, target, durationChoice, links, og, picks, error, details, List.of());
    }

    /**
     * Step 1 with {@code kept} and an alert naming the picks of {@code all} that are gone. An invite's
     * page keeps its generic wording (it never names the meeting type) and adds only the times.
     */
    // S107: the page furniture plus both pick lists.
    @SuppressWarnings("java:S107")
    private TemplateInstance droppedStep(
            AppMessages m,
            BookingTarget target,
            DurationChoice durationChoice,
            BookLinks links,
            OgCard og,
            List<SlotPick> all,
            List<SlotPick> kept
    ) {
        ZoneId zone = ZoneId.of(OwnerSettings.forOwner(target.type().ownerId).timezone);
        var dateFmt = DATE_FMT.withLocale(activeLocale.current());
        var timeFmt = DateTimeFormatter.ofPattern("HH:mm (z)", activeLocale.current());
        // The no-JS fallback names the owner's zone; the tz script relabels it to the viewer's.
        List<DroppedTime> dropped = all
            .stream()
            .filter(p -> !kept.contains(p))
            .map(p -> {
                var start = p.startUtc().atZone(zone);
                return new DroppedTime(p.startUtc().toString(), start.format(dateFmt) + " · " + start.format(timeFmt));
            })
            .toList();
        String error = links.invite() != null ? m.pub_invite_slot_unavailable() : m.pub_set_error_dropped();
        return setStep(m, target, durationChoice, links, og, kept, error, false, dropped);
    }

    /**
     * The picks at a length the type offers whose start is still among that length's bookable slots.
     */
    private List<SlotPick> stillOffered(MeetingType type, List<SlotPick> picks) {
        Map<Integer, Set<String>> starts = new HashMap<>();
        return offeredLengths(type, picks)
            .stream()
            .filter(p -> starts
                .computeIfAbsent(p.minutes(), d -> daySlots(type, d)
                    .stream()
                    .flatMap(day -> day.slots().stream())
                    .map(SlotView::startUtc)
                    .collect(Collectors.toSet()))
                .contains(p.startUtc().toString()))
            .toList();
    }

    private static List<SlotPick> offeredLengths(MeetingType type, List<SlotPick> picks) {
        var allowed = MeetingTypeDuration.allowedDurations(type);
        return picks
            .stream()
            .filter(p -> allowed.contains(p.minutes()))
            .toList();
    }

    /**
     * Why these picks can't go to step 2, or null when they can.
     */
    private static String setRuleError(AppMessages m, MeetingType type, List<SlotPick> picks) {
        int min = type.multiSlotMin == null ? 1 : type.multiSlotMin;
        if (picks.size() < min) {
            return m.pub_set_status_need(min);
        }
        try {
            SetRules.validate(
                    type,
                    picks,
                    MeetingTypeDuration.allowedDurations(type),
                    ZoneId.of(OwnerSettings.forOwner(type.ownerId).timezone)
            );
            return null;
        } catch (BookingValidationException e) {
            return localized(e, m);
        }
    }

    // S107: Qute @CheckedTemplate signatures pass one arg per template variable; param count is inherent.
    @SuppressWarnings("java:S107")
    private TemplateInstance bookTemplate(
            AppMessages m,
            BookingTarget target,
            DurationChoice durationChoice,
            List<DaySlots> byDate,
            String error,
            BookLinks links,
            OgCard og,
            List<String> pick,
            String remove,
            boolean details,
            List<DroppedTime> dropped
    ) {
        MeetingType type = target.type();
        SetPicker picker = null;
        if (type.isMultiSlot()) {
            List<SlotPick> picks;
            try {
                String removed = remove == null ? null : remove.trim();
                picks = SlotPick
                    .parseAll(pick)
                    .stream()
                    .filter(p -> !p.value().equals(removed))
                    .toList();
            } catch (BookingValidationException _) {
                // Tampered or stale ?pick= values: start step 1 over rather than 500.
                picks = List.of();
                error = m.pub_set_error_invalid();
            }
            picker = setPicker(m, type, picks, durationChoice.chosen(), byDate, details, dropped);
        }
        // Resolved EXTRA fields (per-type-else-global), already ordered by position.
        List<BookingField> fields = BookingField.formFor(type.ownerId, type.id);
        // turnstileEnabled drives the widget; site key is public (rendered). The approval
        // flag (type.requiresApproval) + locationType/locationDetail are read off `type`
        // directly in the template for the button wording + location line.
        String bookTitle = m.pub_book_title_prefix() + " " + type.name;
        return Templates
            .book(
                    bookTitle,
                    // keeps the form posting back to the alias URL it was reached at
                    target.urlUser().username,
                    type,
                    byDate,
                    fields,
                    durationChoice,
                    error,
                    new Chrome(Layout.tzBar(m), Layout.TZ_SCRIPT, Layout.CALENDAR_SCRIPT),
                    new Captcha(captchaProviderConfig.provider(), turnstileSiteKey()),
                    writeTargets.mintsMeet(type.ownerId, type),
                    target.settings().ownerName,
                    "",
                    og,
                    links,
                    picker
            );
    }

    private static String setStatus(AppMessages m, int n, int min, int max) {
        if (n < min) {
            return m.pub_set_status_need(min);
        }
        return n < max ? m.pub_set_status_more(n, max - n) : m.pub_set_status_full(n);
    }

    /**
     * Step 1's view of the picks against the slots rendered at {@code chosen} minutes.
     */
    private SetPicker setPicker(
            AppMessages m,
            MeetingType type,
            List<SlotPick> picks,
            int chosen,
            List<DaySlots> days,
            boolean details,
            List<DroppedTime> dropped
    ) {
        ZoneId zone = ZoneId.of(OwnerSettings.forOwner(type.ownerId).timezone);
        int min = type.multiSlotMin == null ? 1 : type.multiSlotMin;
        int max = type.multiSlotMax;
        Map<String, SetRules.Blocked> blocked = new HashMap<>();
        Map<String, Set<SetRules.Blocked>> reasons = new HashMap<>();
        Set<String> rendered = new HashSet<>();
        for (DaySlots day : days) {
            var dayBlocks = EnumSet.noneOf(SetRules.Blocked.class);
            for (SlotView slot : day.slots()) {
                var candidate = new SlotPick(Instant.parse(slot.startUtc()), chosen);
                rendered.add(candidate.value());
                var b = SetRules.blocked(type, picks, candidate, zone);
                blocked.put(slot.startUtc(), b);
                if (b != SetRules.Blocked.NONE) {
                    dayBlocks.add(b);
                }
            }
            reasons.put(day.isoDate(), dayBlocks);
        }
        List<PickRow> rows = picks.stream().map(p -> {
            var start = p.startUtc().atZone(zone);
            return new PickRow(
                    p.value(),
                    p.startUtc().toString(),
                    pickLabel(p, zone),
                    p.minutes(),
                    !rendered.contains(p.value()),
                    start.toLocalDate().toString()
            );
        }).toList();
        Set<String> pickedDates =
                picks
            .stream()
            .map(p -> p.startUtc().atZone(zone).toLocalDate().toString())
            .collect(Collectors.toSet());
        List<String> status = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        for (int n = 0; n <= max; n++) {
            status.add(setStatus(m, n, min, max));
            labels.add(n < min ? m.pub_set_btn_need(min) : m.pub_set_btn_continue(n));
        }
        var allowed = MeetingTypeDuration.allowedDurations(type);
        var lengths = allowed.size() < 2
                ? null
                : m.pub_set_lengths_each(
                                allowed.subList(0, allowed.size() - 1).stream().map(String::valueOf).collect(Collectors.joining(
                                        ", "
                                ))
                        + " "
                        + m.pub_set_or()
                        + " "
                        + allowed.getLast()
        );
        boolean differentDays = !type.multiSlotSameDay;
        var rules =
                min == max ? m.pub_set_rules_exact(min, differentDays) : m.pub_set_rules_range(min, max, differentDays);
        return new SetPicker(
                min,
                max,
                picks,
                blocked,
                rows,
                pickedDates,
                reasons,
                status,
                labels,
                lengths,
                rules,
                type.multiSlotSameDay,
                details,
                dropped
        );
    }

    /**
     * A pick as the rail and the error alerts name it, in the owner's zone.
     */
    private String pickLabel(SlotPick p, ZoneId zone) {
        var start = p.startUtc().atZone(zone);
        return start.format(DATE_FMT.withLocale(activeLocale.current())) + " · " + start.format(TIME_FMT);
    }

    private String turnstileSiteKey() {
        return captchaProviderConfig.turnstileSiteKey().orElse("");
    }

    /**
     * Resolve a raw {@code ?duration=} query value against the type's allowed set. Absent, malformed
     * (non-numeric), or not-allowed all fall back to the type's own default rather than 404ing — a
     * {@code ?duration=} in a URL is something a human may have shared or hand-edited.
     */
    private static DurationChoice resolveDuration(MeetingType type, String rawDuration) {
        List<Integer> allowed = MeetingTypeDuration.allowedDurations(type);
        Integer parsed = null;
        if (rawDuration != null && !rawDuration.isBlank()) {
            try {
                parsed = Integer.parseInt(rawDuration.trim());
            } catch (NumberFormatException _) {
                // Falls through to the type's default below.
            }
        }
        int chosen = (parsed != null && allowed.contains(parsed)) ? parsed : type.durationMinutes;
        return new DurationChoice(chosen, allowed);
    }

    /**
     * Resolved booking target; a non-null {@code earlyExit} page means "render it and stop".
     */
    private record BookingTarget(MeetingType type, OwnerSettings settings, AppUser urlUser, TemplateInstance earlyExit) {}

    /**
     * Resolve {@code {user}/{slug}} to a bookable type: 404 on unknown, bind {@link CurrentOwner} to
     * the type's CREATOR (context is always the creator, whichever alias URL was used), then gate on
     * owner-setup + host readiness. Returns an {@code earlyExit} page (notReady / hostPending)
     * instead of a target when the type isn't bookable yet. Shared by the GET and POST handlers.
     */
    private BookingTarget resolveBookingTarget(String user, String slug, AppMessages m) {
        // 404 if unknown; binds CurrentOwner (may be a co-host alias)
        AppUser urlUser = resolveOwner(user);
        // resolveForAlias: urlUser's own type wins, else a multi-host type urlUser is an ACCEPTED
        // co-host of (secret types still reachable by direct link, as before).
        MeetingType type = MeetingType.resolveForAlias(urlUser.id, slug);
        // Inactive = unlisted AND unbookable (UC-010 BR-007); secret types stay reachable by link.
        if (type == null || !type.active) {
            throw new NotFoundException("No meeting type with slug " + slug);
        }
        currentOwner.set(AppUser.findById(type.ownerId));
        OwnerSettings settings = OwnerSettings.forOwner(type.ownerId);
        if (settings == null) {
            return new BookingTarget(type, null, urlUser, Templates.notReady(m.pub_not_ready_title()));
        }
        if (!meetingHosts.bookable(type)) {
            // A co-host invite is still PENDING (or a host got disabled) — no aliases can book yet.
            return new BookingTarget(type, settings, urlUser, Templates.hostPending(m.pub_host_pending_title()));
        }
        return new BookingTarget(type, settings, urlUser, null);
    }

    /**
     * Batches {@link MeetingTypeDuration#allowedDurations} over a whole type set: one query for
     * every type's configured duration rows (grouped by {@code meetingTypeId}), instead of one
     * SELECT per type. Mirrors {@code allowedDurations}'s own union logic per type -- the type's
     * own {@code durationMinutes} is always an implicit member of its set, even when it has no
     * configured rows at all.
     */
    private static Map<Long, List<Integer>> allowedDurationsByType(List<MeetingType> types) {
        if (types.isEmpty()) {
            return Map.of();
        }
        List<Long> ids = types.stream().map(t -> t.id).toList();
        Map<Long, List<MeetingTypeDuration>> rowsByType = MeetingTypeDuration
            .<MeetingTypeDuration>list("meetingTypeId in ?1", ids)
            .stream()
            .collect(Collectors.groupingBy(d -> d.meetingTypeId));
        Map<Long, List<Integer>> result = new HashMap<>();
        for (MeetingType t : types) {
            List<Integer> all = new ArrayList<>();
            all.add(t.durationMinutes);
            for (MeetingTypeDuration d : rowsByType.getOrDefault(t.id, List.of())) {
                if (d.durationMinutes != t.durationMinutes) {
                    all.add(d.durationMinutes);
                }
            }
            all.sort(Integer::compareTo);
            result.put(t.id, all);
        }
        return result;
    }

    /**
     * The username a landing entry should book at: the owner's own for their types, else the creator's.
     */
    private static String bookUsernameFor(MeetingType t, AppUser landingOwner) {
        if (t.ownerId.equals(landingOwner.id)) {
            return landingOwner.username;
        }
        AppUser creator = AppUser.findById(t.ownerId);
        return creator.username;
    }

    /**
     * Splits the optional "guests" form field on commas/whitespace into a clean email list.
     */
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
    @Path("/{user}/{slug}")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance submitBooking(
            @PathParam("user") String user,
            @PathParam("slug") String slug,
            @RestForm String startUtc,
            @RestForm String inviteeName,
            @RestForm String inviteeEmail,
            // honeypot
            @RestForm String website,
            @RestForm("cf-turnstile-response") String turnstileToken,
            @RestForm("altcha") String altchaSolution,
            @RestForm @DefaultValue("0") int durationMinutes,
            MultivaluedMap<String, String> form
    ) {
        var m = messages.forLocale(activeLocale.current());
        BookingTarget target = resolveBookingTarget(user, slug, m);
        if (target.earlyExit() != null) {
            return target.earlyExit();
        }
        var base = "/" + target.urlUser().username + "/" + target.type().slug;
        return submit(
                m,
                target,
                new BookLinks(base, base + "?duration=", null),
                ogCards.meetingType(user, target.type(), target.settings().ownerName),
                null,
                startUtc,
                inviteeName,
                inviteeEmail,
                website,
                turnstileToken,
                altchaSolution,
                durationMinutes,
                form
        );
    }

    /**
     * {@code POST /{user}?invite=}: books through a single-use invite. The invite names the meeting
     * type; the shared {@link #submit} consumes it inside the booking transaction. A missing
     * {@code invite} parameter is not a route at all (404); a bad one renders the invalid page.
     */
    @POST
    @Path("/{user}")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance submitInvite(
            @PathParam("user") String user,
            @Context UriInfo uriInfo,
            @RestForm String startUtc,
            @RestForm String inviteeName,
            @RestForm String inviteeEmail,
            // honeypot
            @RestForm String website,
            @RestForm("cf-turnstile-response") String turnstileToken,
            @RestForm("altcha") String altchaSolution,
            @RestForm @DefaultValue("0") int durationMinutes,
            MultivaluedMap<String, String> form
    ) {
        if (!hasInvite(uriInfo)) {
            throw new NotFoundException("No such page");
        }
        String invite = uriInfo.getQueryParameters().getFirst(INVITE_PARAM);
        var m = messages.forLocale(activeLocale.current());
        AppUser owner = resolveOwner(user);
        var found = invites.find(owner.id, invite, Instant.now());
        MeetingType invited = found == null ? null : MeetingType.findById(found.meetingTypeId);
        if (invited == null) {
            return Templates.inviteInvalid(m.pub_invite_invalid_title());
        }
        BookingTarget target = resolveBookingTarget(user, invited.slug, m);
        if (target.earlyExit() != null) {
            return target.earlyExit();
        }
        try {
            return submit(
                    m,
                    target,
                    inviteLinks(owner.username, invite),
                    null,
                    invite,
                    startUtc,
                    inviteeName,
                    inviteeEmail,
                    website,
                    turnstileToken,
                    altchaSolution,
                    durationMinutes,
                    form
            );
        } catch (InvalidInviteException _) {
            // Lost the race for the invite (or it was used between find and book).
            return Templates.inviteInvalid(m.pub_invite_invalid_title());
        }
    }

    /**
     * The booking POST shared by the slug and invite routes: books, or bounces back to the form
     * with the message. {@code inviteToken} non-null means the invite route, whose pages must never
     * name the slug (conflict messages embed it, so they are replaced with a generic one there).
     */
    // S107: one param per booking input; both routes forward the same form.
    @SuppressWarnings("java:S107")
    private TemplateInstance submit(
            AppMessages m,
            BookingTarget target,
            BookLinks links,
            OgCard og,
            String inviteToken,
            String startUtc,
            String inviteeName,
            String inviteeEmail,
            String website,
            String turnstileToken,
            String altchaSolution,
            int durationMinutes,
            MultivaluedMap<String, String> form
    ) {
        MeetingType type = target.type();
        // A missing/blank hidden field binds to 0 (@DefaultValue), which must resolve to the type's
        // own default rather than reaching assertDurationAllowed with a bogus value.
        int submittedDuration = durationMinutes > 0 ? durationMinutes : type.durationMinutes;
        // Collect every "answers.<fieldKey>" form param into the answers map (strip the prefix).
        Map<String, String> answers = new HashMap<>();
        for (Map.Entry<String, List<String>> e : form.entrySet()) {
            if (e.getKey().startsWith("answers.")) {
                answers.put(
                        e.getKey().substring("answers.".length()),
                        e.getValue().isEmpty() ? "" : e.getValue().getFirst()
                );
            }
        }

        List<String> rawPicks = form.get("pick");
        if (type.isMultiSlot() && rawPicks != null && !rawPicks.isEmpty()) {
            return submitSet(
                    m,
                    target,
                    links,
                    og,
                    inviteToken,
                    rawPicks,
                    inviteeName,
                    inviteeEmail,
                    website,
                    turnstileToken,
                    altchaSolution,
                    answers,
                    parseGuests(form)
            );
        }
        Booking booking;
        try {
            // book(...) enforces required fields AND the abuse guards (Turnstile + honeypot +
            // per-email/day cap) server-side; the handler just forwards the two raw inputs.
            // Locale is resolved server-side from the request (set by LocaleResolutionFilter).
            String locale = activeLocale.current().getLanguage();
            booking = bookingService.book(
                    type.ownerId,
                    type.slug,
                    Instant.parse(startUtc),
                    inviteeName,
                    inviteeEmail,
                    answers,
                    turnstileToken,
                    altchaSolution,
                    website,
                    locale,
                    parseGuests(form),
                    submittedDuration,
                    inviteToken
            );
        } catch (BookingValidationException | AbuseException | RateLimitException | BookingConflictException be) {
            // Required-field 422 OR an abuse-guard rejection (filled honeypot / failed Turnstile /
            // per-email cap) / slot conflict. Re-render the form inline with the message; do NOT
            // 500, NOT confirm. (Plan 3 has no common BookingException superclass, so catch each.)
            // The invitee's chosen length is preserved on the bounce — not silently reset to default.
            var durationChoice = new DurationChoice(submittedDuration, MeetingTypeDuration.allowedDurations(type));
            String error = inviteToken != null && be instanceof BookingConflictException
                    ? m.pub_invite_slot_unavailable()
                    : be.getMessage();
            return bookTemplate(
                    m,
                    target,
                    durationChoice,
                    daySlots(type, submittedDuration),
                    error,
                    links,
                    og,
                    List.of(),
                    null,
                    false,
                    List.of()
            );
        }
        return confirmationPage(booking, type);
    }

    /**
     * The set POST: books every pick, or bounces. A conflict goes back to step 1 with the picks still
     * offered and the taken ones named; any other refusal goes back to step 2 with the same picks.
     */
    // S107: one param per booking input, as submit.
    @SuppressWarnings("java:S107")
    private TemplateInstance submitSet(
            AppMessages m,
            BookingTarget target,
            BookLinks links,
            OgCard og,
            String inviteToken,
            List<String> rawPicks,
            String inviteeName,
            String inviteeEmail,
            String website,
            String turnstileToken,
            String altchaSolution,
            Map<String, String> answers,
            List<String> guests
    ) {
        MeetingType type = target.type();
        var durationChoice = resolveDuration(type, null);
        List<SlotPick> picks;
        try {
            picks = SlotPick.parseAll(rawPicks);
        } catch (BookingValidationException _) {
            return setStep(m, target, durationChoice, links, og, List.of(), m.pub_set_error_invalid(), false);
        }
        var offered = offeredLengths(type, picks);
        if (offered.size() < picks.size()) {
            return droppedStep(m, target, durationChoice, links, og, picks, offered);
        }
        List<Booking> rows;
        try {
            rows = bookingService.bookSet(
                    type.ownerId,
                    type.slug,
                    picks,
                    inviteeName,
                    inviteeEmail,
                    answers,
                    turnstileToken,
                    altchaSolution,
                    website,
                    activeLocale.current().getLanguage(),
                    guests,
                    inviteToken
            );
        } catch (BookingConflictException e) {
            List<SlotPick> kept;
            try {
                kept = stillOffered(type, picks);
            } catch (CalendarUnavailableException _) {
                return Templates.unavailable(m.pub_unavailable_title());
            }
            if (kept.size() < picks.size()) {
                return droppedStep(m, target, durationChoice, links, og, picks, kept);
            }
            String error = inviteToken != null ? m.pub_invite_slot_unavailable() : e.getMessage();
            return setStep(m, target, durationChoice, links, og, kept, error, false);
        } catch (BookingValidationException | AbuseException | RateLimitException e) {
            String error = e instanceof BookingValidationException bve ? localized(bve, m) : e.getMessage();
            return setStep(m, target, durationChoice, links, og, picks, error, true);
        }
        return rows.size() == 1 ? confirmationPage(rows.getFirst(), type) : setConfirmationPage(rows, type);
    }

    /**
     * One row of the set confirmation: the Booking with its owner-zone fallback labels.
     */
    public record SetRow(Booking booking, String startLabel, String endLabel, int minutes) {}

    /**
     * The confirmation/request-sent page for a freshly booked set, one row per Booking.
     */
    private TemplateInstance setConfirmationPage(List<Booking> rows, MeetingType type) {
        var m = messages.forLocale(activeLocale.current());
        OwnerSettings settings = OwnerSettings.forOwner(type.ownerId);
        ZoneId zone = ZoneId.of(settings.timezone);
        var whenFmt = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy 'at' HH:mm", activeLocale.current());
        Booking first = rows.getFirst();
        var pending = first.status == BookingStatus.PENDING;
        List<SetRow> view = rows
            .stream()
            .map(b -> new SetRow(
                    b,
                    b.startUtc.atZone(zone).format(whenFmt),
                    b.endUtc.atZone(zone).format(TIME_FMT),
                    BookingService.lengthOf(b)
            ))
            .toList();
        // Same offer rule as the single page: no .ics when Google owns the Mirror events.
        boolean googleMirror = first.eventId != null
                && calendarPort.isConnected(type.ownerId)
                && MirrorProvider.of(type.ownerId, first.calendarRef()) == CalendarProvider.GOOGLE;
        return Templates.setConfirmation(
                pending ? m.pub_conf_title_pending() : m.pub_conf_title_confirmed(),
                view,
                type,
                first.effectiveTitle(type),
                settings.ownerName,
                pending,
                Layout.tzBar(m),
                Layout.TZ_SCRIPT,
                mailHealth.undeliveredFor(first.inviteeEmail),
                googleMirror
        );
    }

    /**
     * Renders the confirmation/request-sent page for a freshly created/rescheduled booking.
     */
    private TemplateInstance confirmationPage(Booking booking, MeetingType type) {
        var m = messages.forLocale(activeLocale.current());
        // Server fallback label is owner-tz; the page also carries the booked instant as a
        // data-utc attribute so the shared script can relabel it to the viewer's zone.
        ZoneId zone = ZoneId.of(OwnerSettings.forOwner(type.ownerId).timezone);
        String when = booking.startUtc.atZone(zone).format(LONG_WHEN);
        // absolute instant for data-utc
        String startUtcIso = booking.startUtc.toString();
        // Approval types come back PENDING → "request sent" page (no Meet link yet); auto types
        // come back CONFIRMED → location/Meet confirmation.
        var pending = booking.status == BookingStatus.PENDING;
        String title = pending ? m.pub_conf_title_pending() : m.pub_conf_title_confirmed();
        String location = booking.meetLink != null ? booking.meetLink : type.locationDetail;
        String meetingName = booking.effectiveTitle(type);
        // #195: the mail observers are AFTER_SUCCESS -- synchronous, on the thread that committed
        // bookingService.book(). So by the time we render, either the mail went out or MailSender
        // parked it. No polling needed; the page can just tell the truth.
        boolean mailUndelivered = mailHealth.undeliveredFor(booking.inviteeEmail);
        // #195: whether to OFFER the .ics, not whether to serve it. When the Mirror event is on Google it
        // invites the guest natively and owns the event; an imported second copy has a different
        // UID, so a later reschedule or cancel updates Google's copy and strands the imported one
        // showing the old time. A CalDAV Mirror event invites nobody, so the .ics is offered as in
        // degraded mode. The endpoint itself stays unconditional -- a guest who deliberately
        // goes for the file still gets it.
        boolean googleMirror = booking.eventId != null
                && calendarPort.isConnected(type.ownerId)
                && MirrorProvider.of(type.ownerId, booking.calendarRef()) == CalendarProvider.GOOGLE;
        return Templates.confirmation(
                title,
                booking,
                type,
                meetingName,
                pending,
                location,
                when,
                startUtcIso,
                Layout.tzBar(m),
                Layout.TZ_SCRIPT,
                mailUndelivered,
                googleMirror
        );
    }

    @GET
    @Path("/booking/{manageToken}/manage")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance manage(@PathParam("manageToken") String manageToken) {
        // unguessable key, not id
        Booking booking = Booking.findByManageToken(manageToken);
        if (booking == null || booking.isErased()) {
            // unknown token → 404
            throw new NotFoundException("No booking for that token");
        }
        return renderManage(booking);
    }

    /**
     * The guest's calendar entry for their booking. Keyed by the unguessable manage token, same as
     * every other guest-facing booking route — no session, no owner scoping (the token IS the
     * authorization). Serves the bytes the confirmation mail would have attached, so a booking whose
     * mail failed still ends up in the guest's calendar.
     */
    @GET
    @Path("/booking/{manageToken}/invite.ics")
    @Produces("text/calendar;charset=UTF-8")
    public Response inviteIcs(@PathParam("manageToken") String manageToken) {
        // unguessable key, not id
        Booking booking = Booking.findByManageToken(manageToken);
        if (booking == null || booking.isErased()) {
            throw new NotFoundException("No booking for that token");
        }
        byte[] ics = emailService
            .inviteeIcs(booking.id)
            .orElseThrow(() -> new NotFoundException("No calendar entry for that token"));
        return Response.ok(ics).header("Content-Disposition", "attachment; filename=\"invite.ics\"").build();
    }

    /**
     * Art. 15 access for the invitee: everything calit holds about THIS booking, as a JSON
     * attachment. Keyed by the manage token, same as every other invitee route.
     */
    @GET
    @Path("/booking/{manageToken}/data")
    @Produces(MediaType.APPLICATION_JSON)
    public Response bookingData(@PathParam("manageToken") String manageToken) {
        return Response
            .ok(privacy.exportBooking(manageToken))
            .header("Content-Disposition", "attachment; filename=\"booking-data.json\"")
            // personal data: never kept by a shared cache
            .header(
                    // personal data: never kept by a shared cache
                    HttpHeaders.CACHE_CONTROL,
                    "no-store")
            .build();
    }

    /**
     * Render the invitee's Manage hub (shared by GET manage and POST edit-details).
     */
    private TemplateInstance renderManage(Booking booking) {
        return renderManage(booking, null, null, null);
    }

    /**
     * {@code detailsError} non-null = a refused edit: show it above the form and keep what the invitee
     * typed ({@code titleValue}/{@code descriptionValue}) instead of the stored values.
     */
    private TemplateInstance renderManage(
            Booking booking,
            String detailsError,
            String titleValue,
            String descriptionValue
    ) {
        var m = messages.forLocale(activeLocale.current());
        MeetingType type = MeetingType.findById(booking.meetingTypeId);
        OwnerSettings settings = OwnerSettings.forOwner(type.ownerId);
        if (settings == null) {
            return Templates.notReady(m.pub_not_ready_title());
        }
        // coerceZone, not a bare ZoneId.of: a row written before the save-time guard existed can
        // still hold an unparseable zone, which would 500 this page (calit-4whp).
        ZoneId zone = ZoneId.of(OwnerSettings.coerceZone(settings.timezone));
        List<DaySlots> byDate;
        try {
            // Reschedule freezes the booked length — no picker on this page (design spec ":175").
            // Task 7 already re-checks a reschedule submission at lengthOf(booking); rendering the
            // grid at the type's default here would offer slots that length's own re-check rejects.
            byDate = daySlots(type, BookingService.lengthOf(booking));
        } catch (CalendarUnavailableException e) {
            return Templates.unavailable(m.pub_unavailable_title());
        }
        String current = booking.startUtc.atZone(zone).format(LONG_WHEN);
        // absolute instant for data-utc
        String currentUtcIso = booking.startUtc.toString();
        String guestsCsv =
                BookingGuest
            .activeForBooking(booking.id)
            .stream()
            .map(g -> g.email)
            .collect(Collectors.joining(","));
        return Templates.manage(
                m.pub_manage_title(),
                booking,
                current,
                currentUtcIso,
                byDate,
                Layout.tzBar(m),
                Layout.TZ_SCRIPT,
                Layout.CALENDAR_SCRIPT,
                guestsCsv,
                Objects
                    // raw override
                    .requireNonNullElse(titleValue, Objects.requireNonNullElse(booking.title, "")),
                Objects.requireNonNullElse(descriptionValue, Objects.requireNonNullElse(booking.description, "")),
                type.name,
                type.description == null ? "" : type.description,
                hostInactive(booking),
                type.hidesGuests(),
                privacyConfig.inviteeErasureEnabled(),
                siteInfo.getContactEmail(),
                detailsError,
                siblings(booking, type, zone),
                booking.setId == null ? 0 : bookingService.cancellableOfSet(booking.setId, type.ownerId).size()
        );
    }

    /**
     * One Booking of a set on the manage page: its "k" in the set, whether it is the page's own Booking, and whether
     * it is cancelled or declined.
     */
    public record SetSibling(Booking booking, int k, String startLabel, boolean current, boolean gone) {}

    /**
     * The set's Bookings (one Invitee-facing row each, in time order) for a Booking in a set; empty otherwise.
     */
    private static List<SetSibling> siblings(Booking booking, MeetingType type, ZoneId zone) {
        if (booking.setId == null) {
            return List.of();
        }
        List<Booking> rows = Booking
            .<Booking>set(booking.setId)
            .stream()
            .filter(r -> r.groupId == null || r.ownerId.equals(type.ownerId))
            .toList();
        return IntStream
            .range(0, rows.size())
            .mapToObj(i -> {
                Booking r = rows.get(i);
                return new SetSibling(
                        r,
                        i + 1,
                        r.startUtc.atZone(zone).format(LONG_WHEN),
                        // a co-host's own token lands on the group's Creator row in the list
                        r.groupId == null ? r.id.equals(booking.id) : r.groupId.equals(booking.groupId),
                        r.status == BookingStatus.CANCELLED || r.status == BookingStatus.DECLINED
                );
            })
            .toList();
    }

    /**
     * True when the host whose calendar this booking lives on has been disabled. The token routes
     * are keyed by an unguessable manage token, not by username, so {@link #resolveOwner}'s
     * {@code enabled} guard never sees them — an invitee holding a pre-existing link could still
     * put a NEW time on a departed owner's calendar and mail them (calit-jyck).
     *
     * <p>Scoped to {@code booking.ownerId}, the row the invitee is managing, rather than the type's
     * creator: on a group booking that is whose calendar carries the event.
     *
     * <p>Cancelling stays available whatever this returns — an invitee must always be able to get
     * out of a meeting, and cancelling a departed host's booking is exactly what you'd want.
     */
    private static boolean hostInactive(Booking booking) {
        AppUser host = AppUser.findById(booking.ownerId);
        return host == null || !host.enabled;
    }

    @POST
    @Path("/booking/{manageToken}/edit-details")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    // ownerEditDetails).
    @Transactional
    public TemplateInstance editDetails(
            @PathParam("manageToken") String manageToken,
            @RestForm String title,
            @RestForm String description,
            MultivaluedMap<String, String> form
    ) {
        // Authenticated solely by the unguessable manage token. Re-renders the Manage hub with fresh values.
        Booking existing = Booking.findByManageToken(manageToken);
        if (existing == null || existing.isErased()) {
            throw new NotFoundException("No booking for that token");
        }
        if (hostInactive(existing)) {
            // The rendered page hides this form for a disabled host, so reaching here means a stale
            // tab or a crafted POST. Re-render rather than 404: the token is legitimate and the
            // booking exists, so the honest answer is the hub with its "no longer taking changes"
            // notice and the cancel button still live (calit-jyck).
            return renderManage(existing);
        }
        try {
            bookingService.updateDetails(manageToken, title, description, parseGuests(form), false);
        } catch (BookingValidationException e) {
            return renderManage(existing, localized(e, messages.forLocale(activeLocale.current())), title, description);
        }
        Booking booking = Booking.findByManageToken(manageToken);
        return renderManage(booking);
    }

    @POST
    @Path("/booking/{manageToken}/reschedule")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance rescheduleBooking(@PathParam("manageToken") String manageToken, @RestForm String startUtc) {
        Booking existing = Booking.findByManageToken(manageToken);
        if (existing == null || existing.isErased()) {
            throw new NotFoundException("No booking for that token");
        }
        if (hostInactive(existing)) {
            // Same guard as edit-details: refuse to put a NEW time on a departed host's calendar.
            // Re-render the hub (notice shown, cancel still available) rather than 404 (calit-jyck).
            return renderManage(existing);
        }
        // Time only -- guests are managed separately via /booking/{token}/edit-details. Passing the 2-arg
        // overload leaves the guest set untouched (guestEmails=null).
        Booking booking = bookingService.reschedule(manageToken, Instant.parse(startUtc));
        MeetingType type = MeetingType.findById(booking.meetingTypeId);
        return confirmationPage(booking, type);
    }

    @GET
    @Path("/booking/{manageToken}/cancel")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance cancelConfirmPage(@PathParam("manageToken") String manageToken) {
        var m = messages.forLocale(activeLocale.current());
        // unguessable key, not id
        Booking booking = Booking.findByManageToken(manageToken);
        if (booking == null || booking.isErased()) {
            throw new NotFoundException("No booking for that token");
        }
        if (booking.status == BookingStatus.CANCELLED || booking.status == BookingStatus.DECLINED) {
            // Already gone -> the same terminal page the POST cancel renders.
            return Templates.cancelled(m.pub_cancelled_title(), false);
        }
        MeetingType type = MeetingType.findById(booking.meetingTypeId);
        return Templates.cancelConfirm(
                m.pub_cancel_confirm_title(),
                booking,
                type,
                booking.effectiveTitle(type),
                Layout.TZ_SCRIPT
        );
    }

    @POST
    @Path("/booking/{manageToken}/cancel")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance cancelBooking(@PathParam("manageToken") String manageToken) {
        var m = messages.forLocale(activeLocale.current());
        Booking existing = Booking.findByManageToken(manageToken);
        if (existing == null || existing.isErased()) {
            throw new NotFoundException("No booking for that token");
        }
        // keyed by the token
        bookingService.cancel(manageToken);
        return Templates.cancelled(m.pub_cancelled_title(), false);
    }

    /**
     * "Cancel all" from the manage page or the set confirmation: cancels every Booking of the token's set still held
     * and in the future. Keyed by the token, like cancel.
     */
    @POST
    @Path("/booking/{manageToken}/cancel-all")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance cancelAll(@PathParam("manageToken") String manageToken) {
        var m = messages.forLocale(activeLocale.current());
        boolean nothingLeft = bookingService.cancelSet(manageToken, false).isEmpty();
        return Templates.cancelled(nothingLeft ? m.pub_cancel_all_nothing_h1() : m.pub_cancelled_title(), nothingLeft);
    }

    /**
     * Art. 17 erasure, keyed by the manage token that already proves control of this booking — the
     * same authorization every other invitee route uses, so no new identity check is introduced.
     * 404 when the toggle is off: the manage page then shows the operator's contact address instead
     * of the button, and this route must not remain as a way around that.
     */
    @GET
    @Path("/booking/{manageToken}/erase")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance eraseConfirmPage(@PathParam("manageToken") String manageToken) {
        var m = messages.forLocale(activeLocale.current());
        Booking booking = requireErasableBooking(manageToken);
        MeetingType type = MeetingType.findById(booking.meetingTypeId);
        var upcoming = booking.endUtc.isAfter(Instant.now())
                && (booking.status == BookingStatus.PENDING || booking.status == BookingStatus.CONFIRMED);
        return Templates.eraseConfirm(
                m.pub_erase_confirm_title(),
                booking,
                type,
                booking.effectiveTitle(type),
                upcoming,
                Layout.TZ_SCRIPT,
                erasureWindowDaysFor(booking)
        );
    }

    @POST
    @Path("/booking/{manageToken}/erase")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance erase(@PathParam("manageToken") String manageToken) {
        var m = messages.forLocale(activeLocale.current());
        Booking booking = requireErasableBooking(manageToken);
        // owner_id survives the anonymising erasure below
        Integer erasureWindowDays = erasureWindowDaysFor(booking);
        ErasureReport report = privacy.eraseByManageToken(manageToken);
        return Templates.erased(m.pub_erased_title(), report, siteInfo.getContactEmail(), erasureWindowDays);
    }

    /**
     * This booking's owner's effective retention window in days — the owner's own {@code
     * bookingRetentionDays} override if set, else the instance-wide default, else {@code null}
     * ("keep forever"). Used only to tell the invitee how long their OTHER manage links with this
     * host stay valid (Task 9b) — it plays no part in the erasure itself. Both branches are
     * clamped via {@link OwnerSettings#clampDays(Integer)}: {@code retentionDaysOrDefault} clamps
     * the with-settings-row case, and the missing-row case is routed through the same clamp here
     * for consistency (the instance default is already clamped by {@code PrivacyConfig}, so this
     * is a no-op there, but it keeps both branches provably consistent with the SQL sweep's cap).
     */
    private Integer erasureWindowDaysFor(Booking booking) {
        Integer instanceDefault = privacyConfig.bookingRetentionDays().orElse(null);
        OwnerSettings settings = OwnerSettings.forOwner(booking.ownerId);
        return settings != null
                ? settings.retentionDaysOrDefault(instanceDefault)
                : OwnerSettings.clampDays(instanceDefault);
    }

    /**
     * The booking behind an erasure request, or 404. Covers three cases with one answer: an unknown
     * token, an already-erased booking (its data is gone, so there is nothing to confirm or repeat),
     * and the operator having switched invitee erasure off. A group booking counts as erased only
     * once every host's row is — see {@link Booking#findLiveForPrivacy}.
     */
    private Booking requireErasableBooking(String manageToken) {
        if (!privacyConfig.inviteeErasureEnabled()) {
            throw new NotFoundException("Invitee erasure is disabled on this deployment");
        }
        Booking booking = Booking.findLiveForPrivacy(manageToken);
        if (booking == null) {
            throw new NotFoundException("No booking for that token");
        }
        return booking;
    }

    @GET
    @Path("/guest/{declineToken}/decline")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance guestDeclineConfirm(@PathParam("declineToken") String declineToken) {
        var m = messages.forLocale(activeLocale.current());
        // unguessable key
        BookingGuest guest = BookingGuest.findByDeclineToken(declineToken);
        if (guest == null) {
            throw new NotFoundException("No guest for that token");
        }
        if (guest.status != GuestStatus.INVITED) {
            // already declined/removed
            return Templates.guestDeclined(m.pub_guest_declined_title());
        }
        Booking booking = Booking.findById(guest.bookingId);
        MeetingType type = MeetingType.findById(booking.meetingTypeId);
        return Templates.guestDeclineConfirm(
                m.pub_guest_decline_confirm_title(),
                booking,
                type,
                guest.email,
                declineToken,
                Layout.TZ_SCRIPT
        );
    }

    @POST
    @Path("/guest/{declineToken}/decline")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance guestDecline(@PathParam("declineToken") String declineToken) {
        var m = messages.forLocale(activeLocale.current());
        // keyed by the token; idempotent
        bookingService.declineGuest(declineToken);
        return Templates.guestDeclined(m.pub_guest_declined_title());
    }

    /**
     * Resolve the {user} segment to an owner, 404 if unknown OR DISABLED, and bind CurrentOwner for
     * the request. A disabled account is 404 rather than a rendered "not accepting bookings" page:
     * the route already 404s an unknown username, so this needs no template and no three-locale
     * message, and it does not tell a stranger probing usernames which accounts exist but are
     * switched off (calit-h8mb).
     */
    private AppUser resolveOwner(String user) {
        AppUser owner = AppUser.findByUsername(Usernames.normalize(user));
        if (owner == null || !owner.enabled) {
            throw new NotFoundException("No user " + user);
        }
        currentOwner.set(owner);
        return owner;
    }

    /**
     * Available slots as an ordered per-day list (ISO date + label), chronological, at {@code durationMinutes}.
     */
    private List<DaySlots> daySlots(MeetingType type, int durationMinutes) {
        ZoneId zone = ZoneId.of(OwnerSettings.forOwner(type.ownerId).timezone);
        var from = LocalDate.now(zone);
        // Show the full configured booking horizon; availableSlots(...) also clamps to the same
        // horizon (now + horizonDays) and to min-notice, so this only sets the candidate range.
        LocalDate to = from.plusDays(type.horizonDays);
        Map<String, DaySlots> byIso = new LinkedHashMap<>();
        for (TimeSlot slot : bookingService.availableSlots(type, from, to, Set.of(), durationMinutes)) {
            String isoDate = slot.start().toLocalDate().toString();
            var day = byIso.computeIfAbsent(isoDate, k -> new DaySlots(
                    k,
                    slot.start().format(DATE_FMT.withLocale(activeLocale.current())),
                    new ArrayList<>()
            ));
            day.slots().add(new SlotView(slot.start().format(TIME_FMT), slot.start().toInstant().toString()));
        }
        return new ArrayList<>(byIso.values());
    }

    /**
     * The invitee's language when the service attached a message key, else its English text.
     */
    static String localized(BookingValidationException e, AppMessages m) {
        int limit = e instanceof SetRuleException s ? s.limit : 0;
        return switch (e.messageKey) {
            case "pub_edit_error_title_too_long" -> m.pub_edit_error_title_too_long();
            case "pub_edit_error_description_too_long" -> m.pub_edit_error_description_too_long();
            case "pub_set_status_need" -> m.pub_set_status_need(limit);
            case "pub_set_reason_max" -> m.pub_set_reason_max(limit);
            case "pub_set_reason_same_day" -> m.pub_set_reason_same_day();
            case "pub_set_reason_overlap" -> m.pub_set_reason_overlap();
            case null, default -> e.getMessage();
        };
    }
}
