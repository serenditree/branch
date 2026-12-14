package io.serenditree.branch.user.service;


import io.quarkus.logging.Log;
import io.serenditree.branch.poll.service.api.PollServiceClient;
import io.serenditree.branch.seed.service.api.SeedServiceClient;
import io.serenditree.branch.user.model.entities.Role;
import io.serenditree.branch.user.model.entities.User;
import io.serenditree.branch.user.model.transfer.ExportArchive;
import io.serenditree.branch.user.model.transfer.UserExport;
import io.serenditree.branch.user.repository.api.UserRepository;
import io.serenditree.branch.user.service.api.UserService;
import io.serenditree.branch.user.wind.api.OutgoingWind;
import io.serenditree.fence.authentication.service.api.PasswordService;
import io.serenditree.fence.authorization.repository.api.AuthorizationRepository;
import io.serenditree.fence.model.FenceResponse;
import io.serenditree.fence.model.Principal;
import io.serenditree.fence.model.api.FencePrincipal;
import io.serenditree.fence.model.enums.RoleType;
import io.serenditree.root.util.maple.Maple;
import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;
import jakarta.json.bind.Jsonb;
import jakarta.json.bind.JsonbBuilder;
import jakarta.json.bind.JsonbConfig;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Dependent
public class OrmJoseArgonUserService implements UserService {

    private static final Jsonb EXPORT_JSONB = JsonbBuilder.create(new JsonbConfig().withFormatting(true));

    private final UserRepository userRepository;
    private final PasswordService passwordService;
    private final OutgoingWind outgoingWind;
    private final AuthorizationRepository authorizationRepository;
    private final SeedServiceClient seedServiceClient;
    private final PollServiceClient pollServiceClient;

    @Inject
    public OrmJoseArgonUserService(
        UserRepository userRepository,
        PasswordService passwordService,
        OutgoingWind outgoingWind,
        AuthorizationRepository authorizationRepository,
        SeedServiceClient seedServiceClient,
        PollServiceClient pollServiceClient
    ) {
        this.userRepository = userRepository;
        this.passwordService = passwordService;
        this.outgoingWind = outgoingWind;
        this.authorizationRepository = authorizationRepository;
        this.seedServiceClient = seedServiceClient;
        this.pollServiceClient = pollServiceClient;
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // API
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @Override
    public User retrieveByUsername(final String username) {
        return this.userRepository.retrieveByUsername(username);
    }

    @Override
    public List<User> retrieveBySubstring(final String substring) {
        return this.userRepository.retrieveBySubstring(substring);
    }

    /**
     * Collects everything Serenditree stores about a user into one zip archive.
     *
     * @param id ID of the user.
     * @return {@link ExportArchive} or null if there is no such user.
     */
    @Override
    public ExportArchive export(final Long id) {
        final UserExport user = this.retrieveUserExport(id);
        ExportArchive archive = null;

        if (user != null) {
            final Map<String, String> files = new LinkedHashMap<>();
            files.put("user.json", EXPORT_JSONB.toJson(user));
            try {
                files.put("seeds.json", this.seedServiceClient.exportSeeds(id));
                files.put("gardens.json", this.seedServiceClient.exportGardens(id));
                files.put("polls.json", this.pollServiceClient.export(id));
            } catch (WebApplicationException | ProcessingException e) {
                Log.errorv(e, "Could not collect the data of user {0} for an export.", id);
                throw new WebApplicationException(e, Response.Status.BAD_GATEWAY);
            }
            archive = new ExportArchive(
                id,
                "serenditree-%s-%s.zip".formatted(user.username(), LocalDate.now()),
                this.zip(files)
            );
        }

        return archive;
    }

    @Override
    public FenceResponse delete(final Long id, final boolean includeContributions) {
        if (this.userRepository.deleteById(id) && includeContributions) {
            this.outgoingWind.releaseUserDeleted(id);
        }

        return new FenceResponse(id);
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // AUTH
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @Override
    public FencePrincipal signUp(FencePrincipal principal) {

        User user = new User(
            principal.getUsername(),
            this.passwordService.hash(principal.getPassword()),
            principal.getEmail()
        );

        user.addRole(RoleType.USER);

        return this.userToPrincipal(this.userRepository.create(user));
    }

    @Override
    public FencePrincipal retrievePrincipalByUsername(String username) {

        return this.userToPrincipal(this.userRepository.retrieveByUsername(username));
    }

    @Override
    @Transactional(Transactional.TxType.MANDATORY)
    public void verify(FencePrincipal principal) {
        this.userRepository.verify(principal);
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // SUB: EXPORT
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    /**
     * Collects everything stored about a user in the user database except password-hashes.
     *
     * @param id ID of the user.
     * @return {@link UserExport} or null if there is no such user.
     */
    private UserExport retrieveUserExport(final Long id) {
        final User user = this.userRepository.findById(id);
        UserExport export = null;

        if (user != null) {
            export = new UserExport(
                user.getId(),
                user.getUsername(),
                user.getEmail(),
                user.getCreated(),
                user.getModified(),
                Maple.mapSet(user.getRoles(), Role::getRoleType),
                this.authorizationRepository.retrieveFenceRecordsByUser(id)
            );
        }

        return export;
    }

    /**
     * Writes text files into a zip archive in memory.
     *
     * @param files Contents by filename, in the order of the archive.
     * @return Bytes of the zip archive.
     */
    private byte[] zip(final Map<String, String> files) {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, String> file : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(file.getKey()));
                zip.write(file.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Could not write export archive.", e);
        }

        return bytes.toByteArray();
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // SUB: AUTH
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    private FencePrincipal userToPrincipal(final User user) {
        FencePrincipal principal = null;

        if (user != null) {
            principal = new Principal(user.getId(), user.getUsername(), user.getPassword(), null, user.getEmail());
            principal.setRoleTypes(Maple.mapSetToList(user.getRoles(), Role::getRoleType));
        }

        return principal;
    }
}
