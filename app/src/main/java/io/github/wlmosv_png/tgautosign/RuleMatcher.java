package io.github.wlmosv_png.tgautosign;

import java.util.*;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** Immutable compiled rule set. One cached source per instance, no unbounded global cache.
 * Preserves existing semantics: one rule per line, # comments, /regex/, otherwise substring.
 * Caching does not guarantee bounded regex runtime; no unsafe thread timeout claim is made.
 */
public final class RuleMatcher {
    public static final class Problem {
        public final int line;
        public final String rule;
        public final String detail;
        Problem(int line,String rule,String detail){this.line=line;this.rule=rule;this.detail=detail;}
    }
    private static final class Rule {
        final String source, lower; final Pattern pattern;
        Rule(String s,Pattern p){source=s;lower=s.toLowerCase(Locale.US);pattern=p;}
        boolean matches(String hay,String low){return pattern==null?low.contains(lower):pattern.matcher(hay).find();}
    }
    private static final class Compiled {
        final String source;final List<Rule> rules;final List<Problem> errors;
        Compiled(String source,List<Rule> rules,List<Problem> errors){this.source=source;this.rules=rules;this.errors=Collections.unmodifiableList(errors);}
    }
    private volatile Compiled cached;
    private int compileCount;
    private Compiled compiled(String input) {
        String source=input==null?"":input;
        Compiled c=cached;if(c!=null&&c.source.equals(source))return c;
        synchronized(this){
            c=cached;if(c!=null&&c.source.equals(source))return c;
            List<Rule> rules=new ArrayList<Rule>();List<Problem> errors=new ArrayList<Problem>();
            String[] lines=source.split("\\r?\\n",-1);
            for(int i=0;i<lines.length;i++){
                String rule=lines[i].trim();if(rule.isEmpty()||rule.startsWith("#"))continue;
                if(rule.length()>2&&rule.startsWith("/")&&rule.endsWith("/")){
                    try{rules.add(new Rule(rule,Pattern.compile(rule.substring(1,rule.length()-1),Pattern.CASE_INSENSITIVE)));}
                    catch(PatternSyntaxException e){errors.add(new Problem(i+1,rule,e.getDescription()));}
                }else rules.add(new Rule(rule,null));
            }
            c=new Compiled(source,rules,errors);cached=c;compileCount++;return c;
        }
    }
    public String firstHit(String source,String text){
        if(text==null||text.isEmpty())return null;
        Compiled c=compiled(source);String low=text.toLowerCase(Locale.US);
        for(Rule rule:c.rules)if(rule.matches(text,low))return rule.source;
        return null;
    }
    public List<Problem> problems(String source){return compiled(source).errors;}
    public int ruleCount(String source){return compiled(source).rules.size();}
    synchronized int compilationCount(){return compileCount;}
}
