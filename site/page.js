// Shared by the sub-pages: shows the contact email in the footer when config.js sets one.
(function () {
  var cfg = window.SITE || {};
  var line = document.getElementById("contact-line");
  if (cfg.contactEmail && line) {
    var a = document.createElement("a");
    a.href = "mailto:" + cfg.contactEmail;
    a.textContent = cfg.contactEmail;
    line.appendChild(document.createTextNode("Contact: "));
    line.appendChild(a);
  }
})();
