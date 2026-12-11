package io.serenditree.branch.user.model.entities;

import io.serenditree.branch.user.model.serde.RoleSetDeserializer;
import io.serenditree.branch.user.model.serde.RoleSetSerializer;
import io.serenditree.fence.model.AbstractTimestampedFenceEntity;
import io.serenditree.fence.model.api.FenceEntity;
import io.serenditree.fence.model.api.FenceUser;
import io.serenditree.fence.model.enums.RoleType;
import io.serenditree.root.data.generic.model.validation.ValidationGroups;
import io.serenditree.root.util.oak.OakQuery;
import io.serenditree.root.util.oak.OakEmail;
import io.serenditree.root.util.oak.OakPassword;
import jakarta.json.bind.annotation.JsonbTransient;
import jakarta.json.bind.annotation.JsonbTypeDeserializer;
import jakarta.json.bind.annotation.JsonbTypeSerializer;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Null;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.hibernate.annotations.CacheConcurrencyStrategy;

import java.util.HashSet;
import java.util.Set;


@Entity
@Cacheable
@Table(
    indexes = {
        @Index(name = User.USERNAME_REFERENCE, columnList = User.USERNAME_REFERENCE, unique = true),
        @Index(name = User.EMAIL_REFERENCE, columnList = User.EMAIL_REFERENCE, unique = true)
    }
)
@NamedQuery(
    name = User.RETRIEVE_BY_USERNAME,
    query = "SELECT u " +
            "FROM User u " +
            "WHERE u.username = :" + User.USERNAME_REFERENCE,
    hints = @QueryHint(name = "org.hibernate.cacheable", value = "true")
)
@NamedQuery(
    name = User.RETRIEVE_BY_SUBSTRING,
    query = "SELECT u " +
            "FROM User u " +
            "WHERE lower(u.username) LIKE :" + User.SUBSTRING_REFERENCE + " ESCAPE '" + OakQuery.LIKE_ESCAPE + "' " +
            "ORDER BY u.username",
    hints = @QueryHint(name = "org.hibernate.cacheable", value = "true")
)
@NamedStatement(
    name = User.DELETE_BY_ID,
    statement = "DELETE FROM User " +
                "WHERE " + User.ID_REFERENCE + " = :" + User.ID_REFERENCE
)
public class User extends AbstractTimestampedFenceEntity<Long> implements FenceUser<Role>, FenceEntity<Long> {

    public static final String ID_REFERENCE = "id";
    public static final String USERNAME_REFERENCE = "username";
    public static final String SUBSTRING_REFERENCE = "sub";
    public static final String EMAIL_REFERENCE = "email";

    public static final String RETRIEVE_BY_USERNAME = "User.retrieveByUsername";
    public static final String RETRIEVE_BY_SUBSTRING = "User.retrieveBySubstring";
    public static final String DELETE_BY_ID = "User.deleteById";

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // PERSISTENT
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @Id
    @Null(groups = ValidationGroups.Post.class)
    @NotNull(groups = ValidationGroups.Put.class)
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotNull
    @Size(min = 2, max = 20)
    @Column(name = USERNAME_REFERENCE)
    private String username;

    @Pattern(regexp = OakPassword.HASHED_PASSWORD_REGEX)
    private String password;

    @Size(max = 255)
    @Pattern(regexp = OakEmail.EMAIL_REGEX, flags = Pattern.Flag.CASE_INSENSITIVE)
    @Column(name = EMAIL_REFERENCE)
    private String email;


    @Null(groups = ValidationGroups.Post.class)
    @NotNull(groups = ValidationGroups.Put.class)
    @OneToMany(mappedBy = "user", fetch = FetchType.EAGER, cascade = {CascadeType.ALL}, orphanRemoval = true)
    @JsonbTypeSerializer(RoleSetSerializer.class)
    @JsonbTypeDeserializer(RoleSetDeserializer.class)
    @org.hibernate.annotations.Cache(usage = CacheConcurrencyStrategy.READ_ONLY)
    private Set<Role> roles;

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // CONSTRUCTOR
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    public User() {
    }

    public User(String username, String password, String email) {
        this.username = username;
        this.password = password;
        this.email = email;
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // CONVENIENCE
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    public void addRole(RoleType roleType) {
        if (this.roles == null) {
            this.roles = new HashSet<>();
        }
        this.roles.add(new Role(this, roleType));
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // GETTER/SETTER PERSISTENT
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////


    @Override
    public Long getId() {
        return id;
    }

    @Override
    public void setId(Long id) {
        this.id = id;
    }

    @Override
    public String getUsername() {
        return username;
    }

    @Override
    public void setUsername(String username) {
        this.username = username;
    }

    @Override
    @JsonbTransient
    public String getPassword() {
        return password;
    }

    @Override
    public void setPassword(String password) {
        this.password = password;
    }

    @Override
    @JsonbTransient
    public String getEmail() {
        return email;
    }

    @Override
    public void setEmail(String email) {
        this.email = email;
    }

    @Override
    public Set<Role> getRoles() {
        return roles;
    }

    @Override
    public void setRoles(Set<Role> roles) {
        this.roles = roles;
    }
}
