(() => {
    const dialog = document.querySelector("#delete-plan-dialog");
    const form = document.querySelector("#delete-plan-form");
    const revision = document.querySelector("#delete-plan-revision");
    const cancel = document.querySelector("#cancel-plan-delete");
    if (!dialog || !form || !revision || !cancel) return;

    document.querySelectorAll(".plan-delete-trigger").forEach(button => {
        button.addEventListener("click", () => {
            form.action = button.dataset.deleteAction;
            revision.value = button.dataset.revision;
            dialog.showModal();
            cancel.focus();
        });
    });

    cancel.addEventListener("click", () => dialog.close());
})();
