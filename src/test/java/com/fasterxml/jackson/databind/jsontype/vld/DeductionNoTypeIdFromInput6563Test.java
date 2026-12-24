package com.fasterxml.jackson.databind.jsontype.vld;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.deser.DeserializationProblemHandler;
import com.fasterxml.jackson.databind.exc.InvalidTypeIdException;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.fasterxml.jackson.databind.jsontype.TypeIdResolver;

import static org.junit.Assert.assertThrows;

// [databind#6563]: Deduction must never accept type ids from input
// (like class name in "wrapper array"), not even of registered subtypes
public class DeductionNoTypeIdFromInput6563Test extends BaseMapTest
{
    static class Point { public int x; }

    // Not registered as a subtype
    static class Unregistered { public int x; }

    static class Holder {
        @JsonTypeInfo(use = JsonTypeInfo.Id.DEDUCTION)
        @JsonSubTypes(@JsonSubTypes.Type(Point.class))
        public Object shape;

        public int extra;
    }

    static class DefaultImplHolder {
        @JsonTypeInfo(use = JsonTypeInfo.Id.DEDUCTION, defaultImpl = Point.class)
        public Object shape;
    }

    private final ObjectMapper MAPPER = newJsonMapper();

    public void testDeductionStillWorks() throws Exception {
        Holder h = MAPPER.readValue(a2q("{'shape':{'x':3}}"), Holder.class);
        assertTrue(h.shape instanceof Point);
        assertEquals(3, ((Point) h.shape).x);
    }

    public void testClassNameFromInputRejected() {
        for (Class<?> type : new Class<?>[] { Unregistered.class, Point.class }) {
            InvalidTypeIdException e = assertThrows(InvalidTypeIdException.class,
                    () -> MAPPER.readValue(wrapperArrayJson(type), Holder.class));
            verifyException(e, "Unexpected input");
        }
    }

    // With `defaultImpl`, Array is passed to it as-is: no type id read
    public void testClassNameFromInputIgnoredWithDefaultImpl() {
        MismatchedInputException e = assertThrows(MismatchedInputException.class,
                () -> MAPPER.readValue(wrapperArrayJson(Unregistered.class), DefaultImplHolder.class));
        assertEquals(Point.class, e.getTargetType());
    }

    // Array handled as other non-deducible input: `null` if FAIL_ON_INVALID_SUBTYPE disabled
    public void testClassNameFromInputNullifiedIfNotFailing() throws Exception {
        Holder h = MAPPER.readerFor(Holder.class)
                .without(DeserializationFeature.FAIL_ON_INVALID_SUBTYPE)
                .readValue(wrapperArrayJson(Unregistered.class, ",'extra':4"));
        assertNull(h.shape);
        assertEquals(4, h.extra);
    }

    // ... or if problem handler says so (and Array must be skipped)
    public void testClassNameFromInputNullifiedByProblemHandler() throws Exception {
        ObjectMapper mapper = jsonMapperBuilder()
                .addHandler(new DeserializationProblemHandler() {
                    @Override
                    public JavaType handleMissingTypeId(DeserializationContext ctxt,
                            JavaType baseType, TypeIdResolver idResolver, String failureMsg) {
                        return ctxt.constructType(Void.class);
                    }
                }).build();
        Holder h = mapper.readValue(wrapperArrayJson(Unregistered.class, ",'extra':4"), Holder.class);
        assertNull(h.shape);
        assertEquals(4, h.extra);
    }

    private String wrapperArrayJson(Class<?> type) {
        return wrapperArrayJson(type, "");
    }

    private String wrapperArrayJson(Class<?> type, String trailing) {
        return a2q("{'shape':['"+type.getName()+"',{'x':3}]"+trailing+"}");
    }
}
