// load the camunda-jsonforms-form via script tag injection to allow the bootstrap to propertly setup the public path to allow proper loading of jsonform js chunks

(function () {
  "use strict";
  var src = "../scripts/jsonforms/form/camunda-jsonforms-form.js";
  var el = document.querySelector('script[src="' + src + '"]');
  if (!el) {
    el = document.createElement("script");
    el.type = "module";
    el.src = src;

    document.head.appendChild(el);
  }
})();
