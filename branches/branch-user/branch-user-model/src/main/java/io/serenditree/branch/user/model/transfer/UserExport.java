package io.serenditree.branch.user.model.transfer;

import io.serenditree.fence.model.FenceRecord;
import io.serenditree.fence.model.enums.RoleType;
import io.serenditree.root.util.maple.Maple;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Everything the user service stores about a user, for the right of access and data portability (GDPR Art. 15, 20).
 * Unlike {@link io.serenditree.branch.user.model.entities.User} it includes the email address. The password hash is
 * left out: it is a credential, not information about the user.
 *
 * @param id           ID of the user.
 * @param username     Username.
 * @param email        Email address, if one was given.
 * @param created      Time of the sign-up.
 * @param modified     Time of the last change of the account.
 * @param roles        Roles of the user.
 * @param fenceRecords Records of the user's actions.
 */
public record UserExport(
    Long id,
    String username,
    String email,
    LocalDateTime created,
    LocalDateTime modified,
    Set<RoleType> roles,
    List<FenceRecord> fenceRecords
) {

    /**
     * Keeps the email address and the user's actions out of the logs.
     *
     * @return ID, username and the number of fence records.
     */
    @Override
    public String toString() {
        final Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("id", this.id);
        fields.put("username", this.username);
        fields.put("fenceRecords", this.fenceRecords == null ? 0 : this.fenceRecords.size());

        return Maple.json(fields);
    }
}
