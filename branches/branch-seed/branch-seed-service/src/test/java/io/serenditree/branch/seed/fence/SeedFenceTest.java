package io.serenditree.branch.seed.fence;

import io.serenditree.branch.poll.model.entities.Poll;
import io.serenditree.branch.seed.model.entities.Garden;
import io.serenditree.branch.seed.model.entities.Seed;
import io.serenditree.branch.seed.model.filter.SeedFilter;
import io.serenditree.branch.seed.service.api.GardenService;
import io.serenditree.branch.seed.service.api.SeedService;
import io.serenditree.fence.authorization.service.api.AuthorizationService;
import io.serenditree.fence.model.FenceRecordAssertion;
import io.serenditree.fence.model.api.FencePrincipal;
import io.serenditree.fence.model.enums.FenceActionType;
import io.serenditree.root.data.geo.model.LonLat;
import io.serenditree.root.test.extension.LogLevel;
import io.serenditree.root.test.extension.LogLevelExtension;
import io.serenditree.root.test.extension.LogLevels;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

@ExtendWith({MockitoExtension.class, LogLevelExtension.class})
@LogLevel(LogLevels.INFO)
class SeedFenceTest {

    private static final String SEED_ID = "seed";
    private static final String GARDEN_ID = "garden";
    private static final Long USER_ID = 42L;

    @Mock
    SeedService seedService;
    @Mock
    GardenService gardenService;
    @Mock
    FencePrincipal principal;
    @Mock
    AuthorizationService authorizationService;

    SeedFence seedFence;

    @BeforeEach
    void setUp() {
        lenient().when(this.principal.getId()).thenReturn(USER_ID);
        final WiredSeedFence wiredSeedFence = mock(
            WiredSeedFence.class,
            withSettings()
                .useConstructor(this.seedService, this.gardenService)
                .defaultAnswer(CALLS_REAL_METHODS)
        );
        wiredSeedFence.wire(this.principal, this.authorizationService);
        this.seedFence = wiredSeedFence;
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // CREATE
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @Test
    void createTest() {
        final Poll poll = new Poll("poll");
        final Seed seed = this.buildNewSeed();
        seed.setUserId(1L);
        seed.setPolls(List.of(poll));
        when(this.seedService.create(seed)).thenReturn(seed);

        assertSame(seed, this.seedFence.create(seed));
        // The principal's, whatever the client sent.
        assertEquals(USER_ID, seed.getUserId());
        assertEquals(USER_ID, poll.getUserId());
        verifyNoInteractions(this.gardenService, this.authorizationService);
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // REFERENCES
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @Test
    void createBranchTest() {
        final Seed parent = this.buildSeed(GARDEN_ID);
        parent.setLocation(new LonLat(16.37, 48.2));
        when(this.seedService.retrieveById(SEED_ID)).thenReturn(parent);
        final Seed seed = this.buildNewSeed();
        seed.setParentId(SEED_ID);
        seed.setGardenId("other");

        this.seedFence.create(seed);

        // Placed at the parent, in the parent's garden, whatever the client sent.
        assertEquals(GARDEN_ID, seed.getGardenId());
        assertSame(parent.getLocation(), seed.getLocation());
        verify(this.seedService).create(seed);
        verifyNoInteractions(this.gardenService, this.authorizationService);
    }

    @Test
    void createInGardenTest() {
        final Garden garden = new Garden();
        garden.setId(GARDEN_ID);
        garden.setLocation(new LonLat(16.37, 48.2));
        when(this.gardenService.retrieveById(GARDEN_ID)).thenReturn(garden);
        final Seed seed = this.buildNewSeed();
        seed.setGardenId(GARDEN_ID);

        this.seedFence.create(seed);

        assertSame(garden.getLocation(), seed.getLocation());
        verify(this.seedService).create(seed);
    }

    @Test
    void createOnTrailTest() {
        when(this.seedService.retrieveById(SEED_ID)).thenReturn(this.buildFirstTrailSeed());
        final Seed seed = this.buildNewSeed();
        seed.setTrailId(SEED_ID);

        this.seedFence.create(seed);

        assertTrue(seed.isTrail());
        // The trail is the principal's: its first seed.
        this.assertOwnerChecked(SEED_ID);
        verify(this.seedService).create(seed);
    }

    @Test
    void createOnForeignTrailTest() {
        when(this.seedService.retrieveById(SEED_ID)).thenReturn(this.buildFirstTrailSeed());
        doThrow(new ForbiddenException("Assertion failed.")).when(this.authorizationService).assertThat(any());
        final Seed seed = this.buildNewSeed();
        seed.setTrailId(SEED_ID);

        assertThrows(ForbiddenException.class, () -> this.seedFence.create(seed));
        verify(this.seedService, never()).create(any());
    }

    @Test
    void createOnTrailWithoutFirstSeedTest() {
        this.mockTrailWithoutFirstSeed();
        final Seed seed = this.buildNewSeed();
        seed.setTrailId(SEED_ID);

        this.seedFence.create(seed);

        assertTrue(seed.isTrail());
        assertEquals(SEED_ID, seed.getTrailId());
        this.assertOwnerChecked("second");
        final ArgumentCaptor<SeedFilter> filter = ArgumentCaptor.forClass(SeedFilter.class);
        verify(this.seedService).retrieveByFilter(filter.capture());
        assertEquals(SEED_ID, filter.getValue().getTrailId());
        verify(this.seedService).create(seed);
    }

    @Test
    void createOnForeignTrailWithoutFirstSeedTest() {
        this.mockTrailWithoutFirstSeed();
        doThrow(new ForbiddenException("Assertion failed.")).when(this.authorizationService).assertThat(any());
        final Seed seed = this.buildNewSeed();
        seed.setTrailId(SEED_ID);

        assertThrows(ForbiddenException.class, () -> this.seedFence.create(seed));
        verify(this.seedService, never()).create(any());
    }

    @Test
    void createTrailBranchTest() {
        final Seed parent = this.buildSeed(null);
        parent.setId("parent");
        when(this.seedService.retrieveById("parent")).thenReturn(parent);
        when(this.seedService.retrieveById(SEED_ID)).thenReturn(this.buildFirstTrailSeed());
        final Seed seed = this.buildNewSeed();
        seed.setParentId("parent");
        seed.setTrailId(SEED_ID);

        this.seedFence.create(seed);

        // A trail seed by its trail ID, even if the client says otherwise: so the parent must be the principal's too.
        this.assertOwnerChecked(SEED_ID, "parent");
    }

    @Test
    void createBranchOfUnknownSeedTest() {
        final Seed seed = this.buildNewSeed();
        seed.setParentId(SEED_ID);

        this.assertRejected(seed, "Unknown parent seed.");
    }

    @Test
    void createInUnknownGardenTest() {
        final Seed seed = this.buildNewSeed();
        seed.setGardenId(GARDEN_ID);

        this.assertRejected(seed, "Unknown garden.");
    }

    @ParameterizedTest
    @MethodSource("invalidTrailSource")
    void createOnInvalidTrailTest(final Seed first) {
        when(this.seedService.retrieveById(SEED_ID)).thenReturn(first);
        final Seed seed = this.buildNewSeed();
        seed.setTrailId(SEED_ID);

        this.assertRejected(seed, "Unknown trail.");
    }

    static Stream<Seed> invalidTrailSource() {
        final Seed notTrail = new Seed();
        notTrail.setId(SEED_ID);
        // Trails are referenced by their first seed only.
        final Seed onTrail = new Seed();
        onTrail.setId(SEED_ID);
        onTrail.setTrail(true);
        onTrail.setTrailId("first");

        return Stream.of(null, notTrail, onTrail);
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // UTIL
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    /**
     * Exposes the setters that the container calls on decorators.
     */
    abstract static class WiredSeedFence extends SeedFence {

        WiredSeedFence(final SeedService seedService, final GardenService gardenService) {
            super(seedService, gardenService);
        }

        void wire(final FencePrincipal principal, final AuthorizationService authorizationService) {
            this.setPrincipal(principal);
            this.setAuthorizationService(authorizationService);
        }
    }

    private Seed buildNewSeed() {
        final Seed seed = new Seed();
        seed.setTitle("seed");
        seed.setLocation(new LonLat(16.36, 48.21));

        return seed;
    }

    private Seed buildSeed(final String gardenId) {
        final Seed seed = new Seed();
        seed.setId(SEED_ID);
        seed.setGardenId(gardenId);

        return seed;
    }

    private Seed buildFirstTrailSeed() {
        final Seed first = this.buildSeed(null);
        first.setTrail(true);
        first.setTrailId(SEED_ID);

        return first;
    }

    private void mockTrailWithoutFirstSeed() {
        final Seed second = new Seed();
        second.setId("second");
        second.setTrail(true);
        second.setTrailId(SEED_ID);
        when(this.seedService.retrieveById(SEED_ID)).thenReturn(null);
        when(this.seedService.retrieveByFilter(any())).thenReturn(List.of(second));
    }

    private void assertOwnerChecked(final String... entityIds) {
        final ArgumentCaptor<FenceRecordAssertion> assertions = ArgumentCaptor.forClass(FenceRecordAssertion.class);
        verify(this.authorizationService, times(entityIds.length)).assertThat(assertions.capture());
        assertEquals(
            List.of(entityIds),
            assertions.getAllValues().stream().map(FenceRecordAssertion::getEntityId).toList()
        );
        assertions.getAllValues().forEach(assertion -> {
            assertEquals(USER_ID.toString(), assertion.getUserId());
            assertEquals(FenceActionType.CRUD, assertion.getActionType());
            assertTrue(assertion.isRecordRequired());
        });
    }

    private void assertRejected(final Seed seed, final String message) {
        final WebApplicationException e = assertThrows(
            WebApplicationException.class,
            () -> this.seedFence.create(seed)
        );
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), e.getResponse().getStatus());
        assertEquals(message, e.getMessage());
        verify(this.seedService, never()).create(any());
    }
}
