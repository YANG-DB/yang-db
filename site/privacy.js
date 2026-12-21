// Shows the contact email on the privacy page when config.js sets one.
(function () {
  var e = (window.SITE || {}).contactEmail, s = document.getElementById("privacy-email");
  if (e && s) {
    s.appendChild(document.createTextNode(" or write to "));
    var a = document.createElement("a");
    a.href = "mailto:" + e;
    a.textContent = e;
    s.appendChild(a);
  }
})();
