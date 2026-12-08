from rest_framework.permissions import BasePermission, SAFE_METHODS


DEMO_VIEWER_PREFIX = 'demo_readonly_owner_'


def demo_owner_id(user):
    """None for regular users; a viewer is scoped to one published demo owner."""
    if not user.is_authenticated:
        return None
    group = user.groups.filter(name__startswith=DEMO_VIEWER_PREFIX).order_by('name').first()
    if group is None:
        return None
    suffix = group.name[len(DEMO_VIEWER_PREFIX):]
    return int(suffix) if suffix.isdigit() else 0


class IsAuthorOrReadOnly(BasePermission):
    def has_permission(self, request, view):
        return request.method in SAFE_METHODS or demo_owner_id(request.user) is None

    def has_object_permission(self, request, view, obj):
        if request.method in SAFE_METHODS:
            return True

        return obj.author_id == request.user.pk
    