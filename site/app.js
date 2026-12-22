// Form handling and small interactions. No dependencies.
(function () {
  var cfg = window.SITE || {};
  var form = document.getElementById("engage-form");
  var msg = document.getElementById("form-msg");
  var setup = document.getElementById("setup");
  var interest = document.getElementById("interest");

  if (cfg.contactEmail) {
    var line = document.getElementById("contact-line");
    var a = document.createElement("a");
    a.href = "mailto:" + cfg.contactEmail;
    a.textContent = cfg.contactEmail;
    line.appendChild(document.createTextNode("Contact: "));
    line.appendChild(a);
  }

  setup.addEventListener("change", function () {
    document.getElementById("serverless-note").hidden = setup.value !== "Serverless";
  });

  // The CTA buttons preselect the interest, then scroll to the form (via their #engage link).
  Array.prototype.forEach.call(document.querySelectorAll("[data-interest]"), function (el) {
    el.addEventListener("click", function () { interest.value = el.getAttribute("data-interest"); });
  });

  // Links from other pages can preselect the form: /?interest=design-partner&usecase=retrieval#engage
  var params = new URLSearchParams(window.location.search);
  var wanted = params.get("interest");
  if (wanted && Array.prototype.some.call(interest.options, function (o) { return o.value === wanted; })) interest.value = wanted;
  var uc = params.get("usecase");
  if (uc) {
    Array.prototype.forEach.call(document.querySelectorAll('input[name="usecase"]'), function (b) { if (b.value === uc) b.checked = true; });
  }

  function show(text, ok) {
    msg.textContent = text;
    msg.className = "notice" + (ok ? " ok" : "");
    msg.hidden = false;
  }

  form.addEventListener("submit", function (e) {
    e.preventDefault();
    if (form.website.value) return; // honeypot: bots fill it, people never see it
    if (!form.checkValidity()) { form.reportValidity(); return; }
    if (!cfg.formEndpoint) {
      show("This form is not connected yet, so nothing was sent." +
        (cfg.contactEmail ? " Please email " + cfg.contactEmail + " instead." : ""), false);
      return;
    }
    var data = {};
    new FormData(form).forEach(function (v, k) {
      if (k === "website") return;
      data[k] = k in data ? [].concat(data[k], v) : v;
    });
    data.page = location.href;
    fetch(cfg.formEndpoint, {
      method: "POST",
      headers: { "Content-Type": "application/json", "Accept": "application/json" },
      body: JSON.stringify(data)
    }).then(function (r) {
      if (!r.ok) throw new Error(r.status);
      form.reset();
      document.getElementById("serverless-note").hidden = true;
      show("Thanks. We read every request and will reply by email.", true);
    }).catch(function () {
      show("Sorry, that did not send." + (cfg.contactEmail ? " Please email " + cfg.contactEmail + "." : " Please try again later."), false);
    });
  });
})();
