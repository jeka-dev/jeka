// Counts the pages viewed, without cookie: https://jeka.goatcounter.com (the account also used by jeka.dev).
// The theme loads the next pages without a full reload (navigation.instant), so each page is counted
// from the theme's document$ observable, instead of once when count.js loads.
(function () {
  var last = null;

  function count() {
    var path = location.pathname;
    if (path === last || !window.goatcounter.count) return;
    var referrer = last === null ? document.referrer : location.origin + last;
    last = path;
    window.goatcounter.count({path: path, title: document.title, referrer: referrer});
  }

  window.goatcounter = {no_onload: true};
  var script = document.createElement('script');
  script.async = true;
  script.src = 'https://gc.zgo.at/count.js';
  script.dataset.goatcounter = 'https://jeka.goatcounter.com/count';
  script.onload = count;
  document.head.appendChild(script);

  if (window.document$) window.document$.subscribe(count);
})();
