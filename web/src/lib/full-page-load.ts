/**
 * Loads a page of this site fresh from the server. A client navigation would keep up to three
 * recent pages alive in the background with their state and form values (Next's Cache
 * Components preserve them with React's Activity), so this is used whenever who is signed in
 * changes: nothing typed under one session may outlive it.
 */
export function loadFreshPage(path: string): void {
  window.location.assign(path);
}
