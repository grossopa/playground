// Small mutable state container shared by the builder modules. ES module imports are
// read-only bindings, so shared mutable fields live on this object.
export const store = {
  state: null,
  selected: null,
  dirty: false,
  busy: false,
  syncing: false,
  themeNames: []
};
