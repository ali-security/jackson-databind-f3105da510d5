package com.fasterxml.jackson.databind.views;

import com.fasterxml.jackson.annotation.*;
import com.fasterxml.jackson.databind.BaseMapTest;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;

// [databind#5969] / [databind#5971]: `@JsonView` must be honored for properties
// buffered during property-based-creator collection, for builder-based POJOs
// (and the regular bean path, sibling of #5969).
public class BuilderViewBypass5969And5971Test extends BaseMapTest
{
    static class PublicV { }
    static class AdminV extends PublicV { }

    // Builder-based POJO with a 2-arg property-based creator so the creator is
    // not complete after the first property.
    @JsonDeserialize(builder = User.Builder.class)
    static class User {
        @JsonView(PublicV.class) public final String name;
        @JsonView(PublicV.class) public final String city;
        @JsonView(AdminV.class)  public final String password;

        private User(String n, String c, String p) { name = n; city = c; password = p; }

        @JsonPOJOBuilder(withPrefix = "")
        static class Builder {
            String name, city, password;

            @JsonCreator
            public Builder(@JsonProperty("name") String n, @JsonProperty("city") String c) {
                name = n; city = c;
            }
            @JsonView(PublicV.class) public Builder name(String n)     { name = n; return this; }
            @JsonView(PublicV.class) public Builder city(String c)     { city = c; return this; }
            @JsonView(AdminV.class)  public Builder password(String p) { password = p; return this; }
            public User build() { return new User(name, city, password); }
        }
    }

    // Regular (non-builder) POJO with a 2-arg property-based creator and a
    // view-restricted setter -- sibling case (#5969).
    static class Bean {
        public String name, city;
        protected String password;

        @JsonCreator
        public Bean(@JsonProperty("name") String n, @JsonProperty("city") String c) {
            name = n; city = c;
        }
        @JsonView(AdminV.class)
        public void setPassword(String p) { password = p; }
    }

    // Value for `@JsonUnwrapped` properties below: presence of an unwrapped
    // property routes creator-based deserialization through the
    // "deserializeUsingPropertyBasedWithUnwrapped()" code paths.
    static class Location {
        public String zip;
    }

    // Regular POJO with property-based creator AND unwrapped property (#5969)
    static class UnwrappedBean {
        public String name, city;
        protected String password;

        @JsonUnwrapped
        public Location location;

        @JsonCreator
        public UnwrappedBean(@JsonProperty("name") String n, @JsonProperty("city") String c) {
            name = n; city = c;
        }
        @JsonView(AdminV.class)
        public void setPassword(String p) { password = p; }
    }

    // Regular POJO with view-restricted creator property AND unwrapped property (#5971)
    static class UnwrappedCreatorBean {
        @JsonView(PublicV.class) public final String name;
        @JsonView(AdminV.class) public final String role;

        @JsonUnwrapped
        public Location location;

        @JsonCreator
        public UnwrappedCreatorBean(@JsonProperty("name") String n, @JsonProperty("role") String r) {
            name = n; role = r;
        }
    }

    // Builder-based POJO with property-based creator, unwrapped property and
    // view-restricted regular property (#5969) and creator property (#5971)
    @JsonDeserialize(builder = UnwrappedUser.Builder.class)
    static class UnwrappedUser {
        public final String name, city, role, password;
        public final Location location;

        UnwrappedUser(Builder b) {
            name = b.name; city = b.city; role = b.role; password = b.password;
            location = b.location;
        }

        @JsonPOJOBuilder(withPrefix = "set")
        static class Builder {
            String name, city, role, password;
            Location location;

            @JsonCreator
            public Builder(@JsonProperty("name") String n,
                    @JsonProperty("city") String c,
                    @JsonView(AdminV.class) @JsonProperty("role") String r) {
                name = n; city = c; role = r;
            }
            @JsonView(AdminV.class)
            public Builder setPassword(String p) { password = p; return this; }
            @JsonUnwrapped
            public Builder setLocation(Location l) { location = l; return this; }
            public UnwrappedUser build() { return new UnwrappedUser(this); }
        }
    }

    private final ObjectMapper MAPPER = newJsonMapper();

    public void testBuilderViewHonoredBetweenCreatorProps() throws Exception {
        // password placed BETWEEN the two creator props -> hits the buffering branch
        String json = a2q("{'name':'alice','password':'BYPASS','city':'NY'}");
        User u = MAPPER.readerFor(User.class).withView(PublicV.class).readValue(json);
        assertEquals("alice", u.name);
        assertEquals("NY", u.city);
        assertNull("password should be hidden by active view", u.password);
    }

    public void testBuilderViewHonoredAfterCreatorProps() throws Exception {
        String json = a2q("{'name':'alice','city':'NY','password':'BYPASS'}");
        User u = MAPPER.readerFor(User.class).withView(PublicV.class).readValue(json);
        assertNull("password should be hidden by active view", u.password);
    }

    public void testBuilderAdminViewStillWrites() throws Exception {
        String json = a2q("{'name':'alice','password':'OK','city':'NY'}");
        User u = MAPPER.readerFor(User.class).withView(AdminV.class).readValue(json);
        assertEquals("password should be writable under AdminV", "OK", u.password);
    }

    public void testBeanViewHonoredBetweenCreatorProps() throws Exception {
        String json = a2q("{'name':'alice','password':'BYPASS','city':'NY'}");
        Bean b = MAPPER.readerFor(Bean.class).withView(PublicV.class).readValue(json);
        assertEquals("alice", b.name);
        assertNull("password should be hidden by active view", b.password);
    }

    public void testBeanAdminViewStillWrites() throws Exception {
        String json = a2q("{'name':'alice','password':'OK','city':'NY'}");
        Bean b = MAPPER.readerFor(Bean.class).withView(AdminV.class).readValue(json);
        assertEquals("password should be writable under AdminV", "OK", b.password);
    }

    // [databind#5969]: same, via the unwrapped-property creator path of BeanDeserializer
    public void testUnwrappedBeanViewHonoredBetweenCreatorProps() throws Exception {
        String json = a2q("{'name':'alice','password':'BYPASS','city':'NY','zip':'10001'}");
        UnwrappedBean b = MAPPER.readerFor(UnwrappedBean.class).withView(PublicV.class)
                .readValue(json);
        assertEquals("alice", b.name);
        assertEquals("NY", b.city);
        assertNotNull(b.location);
        assertEquals("10001", b.location.zip);
        assertNull("password should be hidden by active view", b.password);

        json = a2q("{'name':'alice','password':'OK','city':'NY','zip':'10001'}");
        b = MAPPER.readerFor(UnwrappedBean.class).withView(AdminV.class).readValue(json);
        assertEquals("password should be writable under AdminV", "OK", b.password);
    }

    // [databind#5971]: creator property via the unwrapped-property creator path of BeanDeserializer
    public void testUnwrappedBeanCreatorPropViewHonored() throws Exception {
        String json = a2q("{'name':'alice','role':'ADMIN','zip':'10001'}");
        UnwrappedCreatorBean b = MAPPER.readerFor(UnwrappedCreatorBean.class)
                .withView(PublicV.class).readValue(json);
        assertEquals("alice", b.name);
        assertNotNull(b.location);
        assertEquals("10001", b.location.zip);
        assertNull("role should be hidden by active view", b.role);

        b = MAPPER.readerFor(UnwrappedCreatorBean.class).withView(AdminV.class)
                .readValue(json);
        assertEquals("role should be writable under AdminV", "ADMIN", b.role);
    }

    // [databind#5969]: regular property via the unwrapped-property creator path of
    // BuilderBasedDeserializer
    public void testUnwrappedBuilderViewHonoredBetweenCreatorProps() throws Exception {
        String json = a2q("{'name':'alice','password':'BYPASS','city':'NY','zip':'10001'}");
        UnwrappedUser u = MAPPER.readerFor(UnwrappedUser.class).withView(PublicV.class)
                .readValue(json);
        assertEquals("alice", u.name);
        assertEquals("NY", u.city);
        assertNotNull(u.location);
        assertEquals("10001", u.location.zip);
        assertNull("password should be hidden by active view", u.password);

        json = a2q("{'name':'alice','password':'OK','city':'NY','zip':'10001'}");
        u = MAPPER.readerFor(UnwrappedUser.class).withView(AdminV.class).readValue(json);
        assertEquals("password should be writable under AdminV", "OK", u.password);
    }

    // [databind#5971]: creator property via the unwrapped-property creator path of
    // BuilderBasedDeserializer
    public void testUnwrappedBuilderCreatorPropViewHonored() throws Exception {
        String json = a2q("{'name':'alice','city':'NY','role':'ADMIN','zip':'10001'}");
        UnwrappedUser u = MAPPER.readerFor(UnwrappedUser.class).withView(PublicV.class)
                .readValue(json);
        assertEquals("alice", u.name);
        assertEquals("NY", u.city);
        assertNotNull(u.location);
        assertEquals("10001", u.location.zip);
        assertNull("role should be hidden by active view", u.role);

        u = MAPPER.readerFor(UnwrappedUser.class).withView(AdminV.class).readValue(json);
        assertEquals("role should be writable under AdminV", "ADMIN", u.role);
    }
}
