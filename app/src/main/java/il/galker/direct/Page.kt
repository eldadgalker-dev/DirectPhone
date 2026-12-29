// Copyright (c) 1986-2026 Eldad Galker, eldad@galker.com, https://www.galker.com/software/
package il.galker.direct

/**
 * The few scripts the agent runs in the regular Direct page. They only read its state and bring an unread conversation to the front;
 * the page itself is not changed and gets nothing from the app. tools/check_page.mjs runs them against a real page.
 */
object Page {
    const val URL = "https://www.galker.com/software/direct.html"

    /** remembers the received files by their address, because the policy of the page does not let a script fetch them again */
    const val PREPARE = """(function(){var u=URL;if(u.gkdKept)return;var m=u.gkdKept=new Map(),c=u.createObjectURL,r=u.revokeObjectURL;
u.createObjectURL=function(b){var s=c.call(u,b);if(b instanceof Blob)m.set(s,b);return s};
u.revokeObjectURL=function(s){m.delete(s);r.call(u,s)}})()"""

    /** "connected participants,unread messages", or "x" while the page is not up */
    const val PROBE = """(function(){try{return okLinks().length+","+Object.values(UN).reduce(function(s,v){return s+v},0)}catch(e){return "x"}})()"""

    /**
     * The conversation with unread messages, the way a tap on it does, scrolled into view. The open conversation comes first, and it is not
     * replaced while its text box holds a draft: the page has one box for all, and the draft would go to somebody else.
     */
    const val SHOW = """(function(){try{var k=UN[CUR]>0?CUR:Object.keys(UN).find(function(k){return UN[k]>0});if(!k||k!==CUR&&$("tx").value)return;
CUR=k;UN[k]=0;NOTE="";drawContacts();drawLog();if(NARROW())$("chat").scrollIntoView({block:"start"})}catch(e){}})()"""

    /** the page writes its history a moment after a message; this writes it now */
    const val SAVE = """(function(){try{histSave()}catch(e){}})()"""

    const val NAME = """(function(){var a=[].find.call(document.querySelectorAll("a[download]"),function(a){return a.href==="%URL%"});return a?a.download:""})()"""
    const val SIZE = """(function(){var b=URL.gkdKept&&URL.gkdKept.get("%URL%");return b?b.size:-1})()"""
    const val PART = """(function(){var b=URL.gkdKept.get("%URL%"),f=new FileReader();URL.gkdPart="";f.onload=function(){URL.gkdPart=f.result.split(",")[1]};f.readAsDataURL(b.slice(%AT%,%AT%+1048576))})()"""
    const val TAKE = """(function(){var p=URL.gkdPart||"";URL.gkdPart="";return p})()"""
    const val PART_BYTES = 1048576
}
