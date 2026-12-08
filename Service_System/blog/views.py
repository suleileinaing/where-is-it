from rest_framework import serializers, viewsets
from .models import Post, PostObject
from .serializers import PostSerializer
from django.contrib.auth import get_user_model
from django.db import transaction
from rest_framework.decorators import action
from rest_framework.exceptions import ValidationError, NotAuthenticated
from django.db.models import Q, Max, Count
from django.utils import timezone
from django.shortcuts import render, get_object_or_404, redirect

from django.contrib.auth.decorators import login_required
from .forms import PostForm
from rest_framework.permissions import IsAuthenticatedOrReadOnly
from .permissions import IsAuthorOrReadOnly, demo_owner_id

from rest_framework.decorators import api_view, permission_classes
from rest_framework.permissions import IsAuthenticated
from rest_framework.response import Response

from django.core.exceptions import PermissionDenied
from zoneinfo import ZoneInfo

from django.db.models.functions import TruncDate
from django.utils.dateparse import parse_date
def visible_posts(user):
    owner_id = demo_owner_id(user)
    if owner_id is not None:
        return Post.objects.filter(
            author_id=owner_id, source_type__in=('cctv', 'phone'), published_date__isnull=False,
        )
    if user.is_authenticated:
        return Post.objects.filter(Q(source_type='') | Q(author=user))
    return Post.objects.filter(source_type='')


class BlogImages(viewsets.ModelViewSet):
    history_limit = 10
    queryset = Post.objects.all()
    serializer_class = PostSerializer
    permission_classes = [IsAuthenticatedOrReadOnly, IsAuthorOrReadOnly]

    def get_queryset(self):
        records = visible_posts(self.request.user)
        object_class = self.request.query_params.get('object_class', '').strip().lower()
        source_type = self.request.query_params.get('source_type', '').strip().lower()
        if object_class or source_type:
            if not self.request.user.is_authenticated:
                raise NotAuthenticated()
            records = records.exclude(source_type='')
        if object_class:
            records = records.filter(sightings__object_class=object_class).annotate(
                matched_seen_at=Max('sightings__last_seen_at'),
            )
        if source_type:
            if source_type not in ('phone', 'cctv'):
                raise ValidationError({'source_type': 'Choose phone or cctv.'})
            records = records.filter(source_type=source_type)
        ordering = '-matched_seen_at' if object_class else '-last_seen_at'
        return records.prefetch_related('sightings').order_by(ordering, '-published_date', '-id')

    def perform_create(self, serializer):
        with transaction.atomic():
            get_user_model().objects.select_for_update().get(pk=self.request.user.pk)
            record = serializer.save(author=self.request.user, published_date=timezone.now())
            if record.source_type:
                for sighting in record.sightings.all():
                    history = PostObject.objects.filter(
                        post__author=self.request.user, object_class=sighting.object_class,
                        post__source_type=record.source_type,
                    ).order_by('-last_seen_at', '-id')
                    old_ids = list(history.values_list('id', flat=True)[self.history_limit:])
                    PostObject.objects.filter(id__in=old_ids).delete()
                # A shared frame survives until no retained class references it.
                Post.objects.filter(author=self.request.user).exclude(source_type='').filter(
                    sightings__isnull=True,
                ).delete()

    @action(detail=True, methods=['patch'], permission_classes=[IsAuthenticated, IsAuthorOrReadOnly])
    def seen(self, request, pk=None):
        record = self.get_object()
        if not record.source_type:
            raise ValidationError({'source_type': 'This is not a detection post.'})
        seen_at = serializers.DateTimeField().run_validation(request.data.get('last_seen_at'))
        names = serializers.ListField(
            child=serializers.CharField(), allow_empty=False,
        ).run_validation(request.data.get('object_classes'))
        with transaction.atomic():
            record.sightings.filter(object_class__in=names, last_seen_at__lt=seen_at).update(
                last_seen_at=seen_at,
            )
            latest = record.sightings.aggregate(latest=Max('last_seen_at'))['latest']
            if latest and latest > record.last_seen_at:
                record.last_seen_at = latest
                record.save(update_fields=['last_seen_at'])
        record.refresh_from_db()
        return Response(self.get_serializer(record).data)


def post_list(request):
    records = visible_posts(request.user).filter(
        source_type__in=('cctv', 'phone'),
        published_date__isnull=False,
    ) if request.user.is_authenticated else Post.objects.none()
    summary = records.aggregate(
        total_count=Count('id'),
        cctv_count=Count('id', filter=Q(source_type='cctv')),
        phone_count=Count('id', filter=Q(source_type='phone')),
        latest_seen=Max('last_seen_at'),
    )
    available_classes = PostObject.objects.filter(post__in=records).order_by(
        'object_class',
    ).values_list('object_class', flat=True).distinct()
    posts = records.prefetch_related('sightings').order_by('-last_seen_at', '-id')
    
    selected_class = request.GET.get('object_class', '').strip().lower()
    selected_source = request.GET.get('source_type', '').strip().lower()
    if selected_class:
        posts = posts.filter(sightings__object_class=selected_class).annotate(
            matched_seen_at=Max('sightings__last_seen_at'),
        ).order_by('-matched_seen_at', '-id')
    if selected_source not in ('phone', 'cctv'):
        selected_source = ''
    if selected_source in ('phone', 'cctv'):
        posts = posts.filter(source_type=selected_source)
    start_value = request.GET.get("start", "")
    end_value = request.GET.get("end", "")
    date_error = ""

    try:
        start = parse_date(start_value) if start_value else None
        end = parse_date(end_value) if end_value else None

        if (start_value and start is None) or (end_value and end is None):
            raise ValueError

        if start and end and start > end:
            date_error = "시작일은 종료일보다 늦을 수 없습니다."
    except ValueError:
        date_error = "올바른 날짜를 입력해 주세요."

    if date_error:
        posts = posts.none()
    elif start or end:
        posts = posts.annotate(
            published_day=TruncDate("published_date", tzinfo=ZoneInfo("Asia/Seoul"))
        )
        if start:
            posts = posts.filter(published_day__gte=start)
        if end:
            posts = posts.filter(published_day__lte=end)

    return render(
        request,
        'blog/post_list.html',
        {
            **summary,
            "available_classes": available_classes,
            "posts": posts,
            "start_date": start_value,
            "end_date": end_value,
            "date_error": date_error,
            "selected_class": selected_class,
            "selected_source": selected_source,
            "demo_readonly": demo_owner_id(request.user) is not None,
        },
    )
    
def post_detail(request, pk):
    post = get_object_or_404(
        visible_posts(request.user),
        pk=pk,
        published_date__isnull=False,
    )

    return render(
        request,
        'blog/post_detail.html',
        {'post': post, 'objects': [
            {'object_class': row.object_class, 'boxes': row.boxes,
             'last_seen_at': row.last_seen_at.isoformat()} for row in post.sightings.all()
        ], 'selected_class': request.GET.get('object_class', '').strip().lower()},
    )
    
@login_required(login_url='/api-auth/login/')
def post_new(request):
    if demo_owner_id(request.user) is not None:
        raise PermissionDenied('This demo account is read-only.')
    if request.method == 'POST':
        form = PostForm(request.POST, request.FILES)

        if form.is_valid():
            post = form.save(commit=False)
            post.author = request.user
            post.published_date = timezone.now()
            post.save()

            return redirect('post_detail', pk=post.pk)
    else:
        form = PostForm()

    return render(
        request,
        'blog/post_form.html',
        {'form': form},
    )
    
@api_view(['GET'])
@permission_classes([IsAuthenticated])
def current_user(request):
    return Response({
        'id': request.user.pk,
        'username': request.user.username,
    })
    
@login_required(login_url='/api-auth/login/')
def post_edit(request, pk):
    if demo_owner_id(request.user) is not None:
        raise PermissionDenied('This demo account is read-only.')
    post = get_object_or_404(Post, pk=pk)

    if post.author_id != request.user.pk:
        raise PermissionDenied
    if post.source_type:
        raise PermissionDenied('Saved camera frames cannot be edited.')

    if request.method == 'POST':
        form = PostForm(
            request.POST,
            request.FILES,
            instance=post,
        )

        if form.is_valid():
            form.save()
            return redirect('post_detail', pk=post.pk)
    else:
        form = PostForm(instance=post)

    return render(
        request,
        'blog/post_form.html',
        {
            'form': form,
            'is_edit': True,
        },
    )
