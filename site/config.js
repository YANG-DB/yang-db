// Site settings. Fill these in before publishing; nothing else needs editing.
window.SITE = {
  // Where the form posts JSON. "/api/contact" is the Firebase Hosting rewrite to the `contact` function
  // (site-functions/). On any other host, set a full URL (a form service), or "" so the form says it is not
  // connected and sends nothing.
  formEndpoint: "/api/contact",
  // Shown in the footer and in the form's fallback message. Empty = hidden.
  contactEmail: "",
  // The site's public origin, used in llms.txt links by the deploy step (see README.md).
  origin: ""
};
