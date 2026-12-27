package com.recom3.workout;

import java.io.IOException;
import java.util.Arrays;

/** Saving is contingent on successful authentication; autofill never silently submits credentials. */
final class RememberedLogin {
    interface Authentication { void signIn(String username, char[] password) throws IOException; }
    interface Logout { void signOut() throws IOException; }
    static String signOut(RememberedAccount vault, Logout authentication) throws IOException {
        IOException failure = null;
        try { authentication.signOut(); } catch (IOException unavailable) { failure = unavailable; }
        try { vault.forget(); } catch (IOException unavailable) {
            if (failure == null) return "Signed out · could not erase remembered account";
        }
        if (failure != null) throw failure;
        return "Signed out · remembered account erased";
    }
    static String signIn(RememberedAccount vault, Authentication authentication, String username, char[] password, boolean remember) throws IOException {
        char[] copy = remember ? password.clone() : null;
        long action = vault.begin();
        try {
            authentication.signIn(username, password);
            try {
                if (remember) vault.save(username, copy, action); else vault.forget(action);
                return remember ? "Signed in · account remembered" : null;
            } catch (IOException storage) {
                // The bearer is already saved: never misreport a vault error as a failed login.
                return remember ? "Signed in · could not remember account" : "Signed in · could not forget saved account";
            }
        } finally { Arrays.fill(password, '\0'); if (copy != null) Arrays.fill(copy, '\0'); }
    }
}
