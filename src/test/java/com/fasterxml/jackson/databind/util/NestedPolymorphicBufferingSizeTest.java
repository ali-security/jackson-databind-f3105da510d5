package com.fasterxml.jackson.databind.util;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.deser.BeanDeserializerFactory;
import com.fasterxml.jackson.databind.deser.DefaultDeserializationContext;
import com.fasterxml.jackson.databind.deser.DeserializerFactory;

/**
 * Regression tests for [databind#6482] (GHSA-wvjw-39xc-4jxc): when type ids
 * of nested polymorphic values come after other properties, each nesting
 * level buffers its whole sub-tree, read from the buffer of its parent.
 * If buffered content was copied at every level, amount of content buffered
 * would be {@code O(size * depth)}; it must instead remain linear wrt size
 * of input.
 */
public class NestedPolymorphicBufferingSizeTest extends BaseMapTest
{
    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "type")
    @JsonSubTypes({ @JsonSubTypes.Type(value = Group.class, name = "group"),
        @JsonSubTypes.Type(value = Leaf.class, name = "leaf") })
    static abstract class Node { }

    static class Group extends Node {
        public String name;
        public List<Node> children;
    }

    static class Leaf extends Node {
        public int[] data;
    }

    static class ExtWrapper {
        @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.EXTERNAL_PROPERTY,
                property = "kind")
        @JsonSubTypes({ @JsonSubTypes.Type(value = ExtGroup.class, name = "group"),
            @JsonSubTypes.Type(value = ExtLeaf.class, name = "leaf") })
        public Object value;
    }

    static class ExtGroup {
        public String name;
        public List<ExtWrapper> children;
    }

    static class ExtLeaf {
        public int[] data;
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.DEDUCTION)
    @JsonSubTypes({ @JsonSubTypes.Type(DeducedGroup.class), @JsonSubTypes.Type(DeducedLeaf.class) })
    static abstract class DeducedNode { }

    static class DeducedGroup extends DeducedNode {
        public List<DeducedNode> children;
        public int level;
    }

    static class DeducedLeaf extends DeducedNode {
        public int[] data;
    }

    /**
     * Context that keeps track of all buffers deserializers create for
     * buffering input.
     */
    @SuppressWarnings("serial")
    static class TrackingContext extends DefaultDeserializationContext
    {
        final List<TokenBuffer> buffers;

        TrackingContext(List<TokenBuffer> buffers) {
            super(BeanDeserializerFactory.instance, null);
            this.buffers = buffers;
        }

        TrackingContext(TrackingContext src, DeserializationConfig config,
                JsonParser p, InjectableValues values) {
            super(src, config, p, values);
            buffers = src.buffers;
        }

        TrackingContext(TrackingContext src, DeserializationConfig config) {
            super(src, config);
            buffers = src.buffers;
        }

        TrackingContext(TrackingContext src, DeserializerFactory factory) {
            super(src, factory);
            buffers = src.buffers;
        }

        @Override
        public DefaultDeserializationContext with(DeserializerFactory factory) {
            return new TrackingContext(this, factory);
        }

        @Override
        public DefaultDeserializationContext createInstance(DeserializationConfig config,
                JsonParser p, InjectableValues values) {
            return new TrackingContext(this, config, p, values);
        }

        @Override
        public DefaultDeserializationContext createDummyInstance(DeserializationConfig config) {
            return new TrackingContext(this, config);
        }

        @Override
        public TokenBuffer bufferForInputBuffering(JsonParser p) {
            TokenBuffer tb = super.bufferForInputBuffering(p);
            buffers.add(tb);
            return tb;
        }
    }

    private final static int DEPTH = 150;
    private final static int LEAF_LENGTH = 3000;

    private final List<TokenBuffer> _buffers = new ArrayList<>();

    private final ObjectMapper MAPPER = new ObjectMapper(new JsonFactory(), null,
            new TrackingContext(_buffers));

    // As.PROPERTY: type id after "name" and "children" at every level
    public void testTypeIdLastBufferingIsLinear() throws Exception
    {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < DEPTH; ++i) {
            sb.append("{'name':'g").append(i).append("','children':[");
        }
        sb.append("{'data':").append(_leafArray(LEAF_LENGTH)).append(",'type':'leaf'}");
        for (int i = DEPTH; --i >= 0; ) {
            sb.append(",{'data':[").append(i).append("],'type':'leaf'}],'type':'group'}");
        }
        final String json = a2q(sb.toString());

        Node n = MAPPER.readValue(json, Node.class);
        for (int i = 0; i < DEPTH; ++i) {
            n = ((Group) n).children.get(0);
        }
        assertEquals(LEAF_LENGTH, ((Leaf) n).data.length);
        _verifyLinear(json);
    }

    // As.EXTERNAL_PROPERTY: type id after the value at every level
    public void testExternalTypeIdLastBufferingIsLinear() throws Exception
    {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < DEPTH; ++i) {
            sb.append("{'value':{'name':'g").append(i).append("','children':[");
        }
        sb.append("{'value':{'data':").append(_leafArray(LEAF_LENGTH)).append("},'kind':'leaf'}");
        for (int i = DEPTH; --i >= 0; ) {
            sb.append(",{'value':{'data':[").append(i).append("]},'kind':'leaf'}]},'kind':'group'}");
        }
        final String json = a2q(sb.toString());

        ExtWrapper w = MAPPER.readValue(json, ExtWrapper.class);
        for (int i = 0; i < DEPTH; ++i) {
            w = ((ExtGroup) w.value).children.get(0);
        }
        assertEquals(LEAF_LENGTH, ((ExtLeaf) w.value).data.length);
        _verifyLinear(json);
    }

    // Id.DEDUCTION: properties buffered at every level until type is deduced
    public void testDeductionBufferingIsLinear() throws Exception
    {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < DEPTH; ++i) {
            sb.append("{'children':[");
        }
        sb.append("{'data':").append(_leafArray(LEAF_LENGTH)).append("}");
        for (int i = DEPTH; --i >= 0; ) {
            sb.append(",{'data':[").append(i).append("]}],'level':").append(i).append('}');
        }
        final String json = a2q(sb.toString());

        DeducedNode n = MAPPER.readValue(json, DeducedNode.class);
        for (int i = 0; i < DEPTH; ++i) {
            n = ((DeducedGroup) n).children.get(0);
        }
        assertEquals(LEAF_LENGTH, ((DeducedLeaf) n).data.length);
        _verifyLinear(json);
    }

    /*
    /**********************************************************************
    /* Helper methods
    /**********************************************************************
     */

    // Total number of tokens stored in all buffers must remain linear wrt input
    // (content is buffered once, plus a few tokens per level); if each level
    // copied its sub-tree, it would be about DEPTH * LEAF_LENGTH tokens.
    private void _verifyLinear(String json) throws Exception
    {
        final int inputTokens = _countInputTokens(json);
        final long buffered = _countBufferedTokens();
        assertFalse("No buffers tracked", _buffers.isEmpty());
        assertTrue("Buffered "+buffered+" tokens for input of "+inputTokens
                +" tokens (nesting depth "+DEPTH+"): should be linear wrt input size",
                buffered < 2L * inputTokens);
    }

    private int _countInputTokens(String json) throws Exception {
        int count = 0;
        try (JsonParser p = MAPPER.createParser(json)) {
            while (p.nextToken() != null) {
                ++count;
            }
        }
        return count;
    }

    // Number of actual tokens (not references to buffered content) in all
    // tracked buffers
    private long _countBufferedTokens() {
        final int tokenTypes = com.fasterxml.jackson.core.JsonToken.values().length;
        long count = 0;
        for (TokenBuffer tb : _buffers) {
            for (TokenBuffer.Segment seg = tb._first; seg != null; seg = seg.next()) {
                for (int i = 0; i < TokenBuffer.Segment.TOKENS_PER_SEGMENT; ++i) {
                    final int raw = seg.rawType(i);
                    if ((raw > 0) && (raw < tokenTypes)) {
                        ++count;
                    }
                }
            }
        }
        return count;
    }

    private static String _leafArray(int length) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < length; ++i) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(i);
        }
        return sb.append(']').toString();
    }
}
