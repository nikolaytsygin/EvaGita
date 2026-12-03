package com.eva.evagita.service;

import com.eva.evagita.model.Task;
import com.fasterxml.jackson.databind.*;
import java.net.URI;
import java.util.*;

/** Allowlisted document data, never executable HTML. Plain description remains searchable. */
public final class TaskDescription {
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final Set<String> BLOCKS=Set.of("paragraph","heading","bulletList","orderedList","taskList","blockquote","codeBlock","horizontalRule");
    private static final Set<String> FONTS=Set.of("Golos Text","Arial","Georgia");
    private static final Set<String> SIZES=Set.of("14px","16px","18px","20px","24px");
    private TaskDescription() {}
    public record Document(String json,String text) {}
    public static Document parse(String raw) {
        try {
            if(raw.length()>200000) throw new IllegalArgumentException();
            JsonNode root=JSON.readTree(raw); StringBuilder text=new StringBuilder(); int[] count={0};
            if(root==null || !"doc".equals(root.path("type").asText())) throw new IllegalArgumentException();
            validate(root,0,count,text);
            if(text.length()>100000) throw new IllegalArgumentException();
            String plain=text.toString(); if(plain.endsWith("\n")) plain=plain.substring(0,plain.length()-1);
            return new Document(JSON.writeValueAsString(root),plain);
        } catch(Exception failure) { throw new IllegalArgumentException("Invalid description document"); }
    }
    private static void keys(JsonNode node,Set<String> allowed) { node.fieldNames().forEachRemaining(k->{if(!allowed.contains(k))throw new IllegalArgumentException();}); }
    private static void validate(JsonNode node,int depth,int[] count,StringBuilder text) {
        if(!node.isObject() || depth>30 || ++count[0]>20000) throw new IllegalArgumentException();
        keys(node,Set.of("type","attrs","content","text","marks"));
        String type=node.path("type").asText();
        if(!Set.of("doc","paragraph","heading","bulletList","orderedList","listItem","taskList","taskItem","blockquote","codeBlock","horizontalRule","hardBreak","text").contains(type))throw new IllegalArgumentException();
        JsonNode attrs=node.get("attrs");
        if(attrs!=null) {
            if(!attrs.isObject())throw new IllegalArgumentException();
            Set<String> allowed=switch(type){case "heading"->Set.of("level");case "orderedList"->Set.of("start","type");case "taskItem"->Set.of("checked");case "codeBlock"->Set.of("language");default->Set.of();};keys(attrs,allowed);
            if(type.equals("heading") && (!attrs.path("level").isInt() || !Set.of(2,3).contains(attrs.path("level").asInt())))throw new IllegalArgumentException();
            if(type.equals("taskItem") && !attrs.path("checked").isBoolean())throw new IllegalArgumentException();
            if(type.equals("orderedList") && (attrs.has("start") && (!attrs.get("start").isInt() || attrs.get("start").asInt()<1 || attrs.get("start").asInt()>100000)))throw new IllegalArgumentException();
            if(type.equals("orderedList") && attrs.hasNonNull("type"))throw new IllegalArgumentException();
            if(type.equals("codeBlock") && attrs.hasNonNull("language"))throw new IllegalArgumentException();
        }
        if(type.equals("heading") && attrs==null || type.equals("taskItem") && attrs==null)throw new IllegalArgumentException();
        if(node.has("text") && (!type.equals("text") || !node.get("text").isTextual()))throw new IllegalArgumentException();
        if(type.equals("text")) {if(!node.has("text") || node.path("text").asText().isEmpty())throw new IllegalArgumentException();text.append(node.path("text").asText());}
        if(type.equals("hardBreak"))text.append('\n');
        if(node.has("marks")) {
            if(!type.equals("text") || !node.get("marks").isArray() || node.get("marks").size()>8)throw new IllegalArgumentException();
            for(JsonNode mark:node.get("marks")) {
                keys(mark,Set.of("type","attrs"));String m=mark.path("type").asText();
                if(!Set.of("bold","italic","underline","strike","code","link","textStyle").contains(m))throw new IllegalArgumentException();
                JsonNode a=mark.get("attrs");
                if(m.equals("link")) {
                    if(a==null || !a.isObject())throw new IllegalArgumentException();keys(a,Set.of("href","target","rel","class"));
                    String href=a.path("href").asText();if(!safeLink(href))throw new IllegalArgumentException();
                    if(a.hasNonNull("class") || a.hasNonNull("target") && !"_blank".equals(a.get("target").asText()) || a.hasNonNull("rel") && !Set.of("noopener noreferrer","noopener noreferrer nofollow").contains(a.get("rel").asText()))throw new IllegalArgumentException();
                } else if(m.equals("textStyle")) {
                    if(a==null || !a.isObject())throw new IllegalArgumentException();keys(a,Set.of("fontFamily","fontSize"));
                    if(a.hasNonNull("fontFamily") && !FONTS.contains(a.get("fontFamily").asText()) || a.hasNonNull("fontSize") && !SIZES.contains(a.get("fontSize").asText()))throw new IllegalArgumentException();
                } else if(a!=null && (!a.isObject() || !a.isEmpty()))throw new IllegalArgumentException();
            }
        }
        JsonNode content=node.get("content");
        if(content!=null) {
            if(!content.isArray() || Set.of("text","hardBreak","horizontalRule").contains(type))throw new IllegalArgumentException();
            for(JsonNode child:content) {
                String t=child.path("type").asText();boolean ok=switch(type){case "paragraph","heading"->Set.of("text","hardBreak").contains(t);case "codeBlock"->t.equals("text");case "bulletList","orderedList"->t.equals("listItem");case "taskList"->t.equals("taskItem");default->BLOCKS.contains(t);};
                if(!ok)throw new IllegalArgumentException();validate(child,depth+1,count,text);
            }
        }
        if(Set.of("paragraph","heading","codeBlock","horizontalRule").contains(type))text.append('\n');
    }
    private static boolean safeLink(String value) {
        try {URI u=URI.create(value);return value.length()<=2048 && value.chars().noneMatch(c->c<=32||c==127) && Set.of("http","https").contains(u.getScheme()) && u.getHost()!=null && u.getRawUserInfo()==null;}catch(Exception e){return false;}
    }
    public static void apply(Task incoming,Task existing) {
        if(incoming.descriptionDocumentProvided()) {
            String raw=incoming.getDescriptionDocument();
            if(raw==null) { existing.setDescriptionDocument(null); existing.setDescription(incoming.getDescription()); }
            else { Document doc=parse(raw);existing.setDescriptionDocument(doc.json());existing.setDescription(doc.text()); }
        } else {
            if(!Objects.equals(incoming.getDescription(),existing.getDescription()))existing.setDescriptionDocument(null);
            existing.setDescription(incoming.getDescription());
        }
    }
}
