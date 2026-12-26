const show = () => document.getElementById("page").textContent = "Page " + location.pathname;

document.querySelector("nav").addEventListener("click", event => {
    if (event.target.href) {
        event.preventDefault();
        history.pushState(null, "", event.target.href);
        show();
    }
});
addEventListener("popstate", show);
show();
