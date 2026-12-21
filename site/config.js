// Site settings. Fill these in before publishing; nothing else needs editing.
window.SITE = {
  // Where the form posts JSON (a Formspree/Tally/Getform URL, or an AWS API Gateway + Lambda endpoint).
  // Empty = the form tells the visitor it is not connected yet and nothing is sent.
  formEndpoint: "",
  // Shown in the footer and in the form's fallback message. Empty = hidden.
  contactEmail: "",
  // The site's public origin, used in llms.txt links by the deploy step (see README.md).
  origin: ""
};
