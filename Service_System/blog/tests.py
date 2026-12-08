from django.contrib.auth import get_user_model
from rest_framework import status
from rest_framework.test import APITestCase

from .models import Post, PostObject

import tempfile
from io import BytesIO

from PIL import Image
from django.core.files.uploadedfile import SimpleUploadedFile
from django.test import override_settings

from django.utils import timezone

from rest_framework.authtoken.models import Token

class PostAPITests(APITestCase):
    def test_get_empty_post_list(self):
        response = self.client.get('/api_root/Post/')

        self.assertEqual(
            response.status_code,
            status.HTTP_200_OK,
        )
        self.assertEqual(response.json(), [])

    def test_get_existing_post(self):
        user = get_user_model().objects.create_user(
            username='testuser',
            password='test-password',
        )

        Post.objects.create(
            author=user,
            title='Test photo',
            text='My test post',
            image='blog_image/test.jpg',
        )

        response = self.client.get('/api_root/Post/')
        data = response.json()

        self.assertEqual(
            response.status_code,
            status.HTTP_200_OK,
        )
        self.assertEqual(len(data), 1)
        self.assertEqual(data[0]['title'], 'Test photo')
        self.assertEqual(data[0]['text'], 'My test post')
        self.assertEqual(data[0]['author'], user.pk)
        self.assertTrue(
            data[0]['image'].endswith('/media/blog_image/test.jpg')
        )
        
    def test_post_without_required_fields_is_rejected(self):
        user = get_user_model().objects.create_user(
            username='validationuser',
            password='test-password',
        )
        self.client.force_authenticate(user=user)

        response = self.client.post(
            '/api_root/Post/',
            {},
            format='multipart',
        )

        self.assertEqual(
            response.status_code,
            status.HTTP_400_BAD_REQUEST,
        )
        self.assertIn('title', response.data)
        self.assertIn('image', response.data)
        self.assertEqual(Post.objects.count(), 0)

    def test_create_post_with_image(self):
        user = get_user_model().objects.create_user(
            username='uploader',
            password='test-password',
        )
        self.client.force_authenticate(user=user)

        buffer = BytesIO()
        Image.new('RGB', (10, 10), color='blue').save(
            buffer,
            format='PNG',
        )
        image = SimpleUploadedFile(
            'test.png',
            buffer.getvalue(),
            content_type='image/png',
        )

        with tempfile.TemporaryDirectory() as media_dir:
            with override_settings(MEDIA_ROOT=media_dir):
                response = self.client.post(
                    '/api_root/Post/',
                    {
                        'author': user.pk,
                        'title': 'Upload test',
                        'text': 'Uploaded through the API',
                        'image': image,
                    },
                    format='multipart',
                )

                self.assertEqual(
                    response.status_code,
                    status.HTTP_201_CREATED,
                )
                self.assertEqual(Post.objects.count(), 1)

                post = Post.objects.get()
                self.assertEqual(post.title, 'Upload test')
                self.assertEqual(post.author, user)
                self.assertTrue(
                    post.image.storage.exists(post.image.name)
                )
    def test_publish_post_and_display_title(self):
        user = get_user_model().objects.create_user(
            username='publisher',
            password='test-password',
        )
        post = Post.objects.create(
            author=user,
            title='Published photo',
            text='Publishing test',
            image='blog_image/test.jpg',
        )

        self.assertIsNone(post.published_date)

        post.publish()
        post.refresh_from_db()

        self.assertIsNotNone(post.published_date)
        self.assertEqual(str(post), 'Published photo')
        
    def test_homepage_shows_only_own_published_camera_posts(self):
        user = get_user_model().objects.create_user(username='blogreader', password='test-password')
        other = get_user_model().objects.create_user(username='otherreader')
        published = Post.objects.create(
            author=user, title='Published photo', image='blog_image/test.jpg',
            source_type='cctv', camera_name='CCTV', last_seen_at=timezone.now(),
            published_date=timezone.now(),
        )
        Post.objects.create(author=user, title='Draft photo', source_type='cctv')
        Post.objects.create(author=user, title='Old midterm photo', published_date=timezone.now())
        Post.objects.create(author=other, title='Other camera', source_type='phone', published_date=timezone.now())
        self.client.force_login(user)
        response = self.client.get('/')
        self.assertEqual(response.status_code, 200)
        self.assertEqual(list(response.context['posts']), [published])
        self.assertEqual(response.context['cctv_count'], 1)
        self.assertContains(response, 'Published photo')
        self.assertNotContains(response, 'Draft photo')
        self.assertNotContains(response, 'Old midterm photo')
        self.assertNotContains(response, 'Other camera')

    def test_guest_sees_welcome_instead_of_old_photos(self):
        user = get_user_model().objects.create_user(username='welcomeuser')
        Post.objects.create(author=user, title='Old midterm photo', published_date=timezone.now())
        response = self.client.get('/')
        self.assertContains(response, '내 발견 기록 보기')
        self.assertNotContains(response, 'Old midterm photo')
        login = self.client.get('/api-auth/login/')
        self.assertEqual(login.status_code, 200)
        self.assertContains(login, 'id_username')
        self.assertContains(login, '나의 발견 기록')

    def test_author_can_delete_own_post(self):
        author = get_user_model().objects.create_user(
            username='delete_author',
            password='test-password',
        )

        post = Post.objects.create(
            author=author,
            title='My photo',
            text='Delete test',
            image='blog_image/test.jpg',
        )

        self.client.force_authenticate(user=author)

        response = self.client.delete(
            f'/api_root/Post/{post.pk}/'
        )

        self.assertEqual(
            response.status_code,
            status.HTTP_204_NO_CONTENT,
        )
        self.assertFalse(
            Post.objects.filter(pk=post.pk).exists()
        )

    def test_other_user_cannot_delete_post(self):
        author = get_user_model().objects.create_user(
            username='original_author',
            password='test-password',
        )
        other_user = get_user_model().objects.create_user(
            username='other_user',
            password='test-password',
        )

        post = Post.objects.create(
            author=author,
            title='Protected photo',
            text='Another user cannot delete this',
            image='blog_image/test.jpg',
        )

        self.client.force_authenticate(user=other_user)

        response = self.client.delete(
            f'/api_root/Post/{post.pk}/'
        )

        self.assertEqual(
            response.status_code,
            status.HTTP_403_FORBIDDEN,
        )
        self.assertTrue(
            Post.objects.filter(pk=post.pk).exists()
        )
        
    def test_detail_only_shows_published_post(self):
        user = get_user_model().objects.create_user(
            username='detailreader',
            password='test-password',
        )

        published = Post.objects.create(
            author=user,
            title='Published detail',
            text='Photo description',
            image='blog_image/test.jpg',
            published_date=timezone.now(),
        )

        draft = Post.objects.create(
            author=user,
            title='Private draft',
            text='Not published yet',
            image='blog_image/draft.jpg',
            published_date=None,
        )

        response = self.client.get(
            f'/post/{published.pk}/'
        )

        self.assertEqual(response.status_code, 200)
        self.assertTemplateUsed(
            response,
            'blog/post_detail.html',
        )
        self.assertContains(response, 'Published detail')
        self.assertContains(response, 'Photo description')

        draft_response = self.client.get(
            f'/post/{draft.pk}/'
        )

        self.assertEqual(draft_response.status_code, 404)
        
    def test_logged_in_user_can_open_upload_form(self):
        user = get_user_model().objects.create_user(
            username='formreader',
            password='test-password',
        )
        self.client.force_login(user)

        response = self.client.get('/post/new/')

        self.assertEqual(response.status_code, 200)
        self.assertTemplateUsed(
            response,
            'blog/post_form.html',
        )
        self.assertIn('form', response.context)

    def test_web_upload_rejects_missing_fields(self):
        user = get_user_model().objects.create_user(
            username='formvalidator',
            password='test-password',
        )
        self.client.force_login(user)

        response = self.client.post('/post/new/', {})

        self.assertEqual(response.status_code, 200)
        self.assertTemplateUsed(
            response,
            'blog/post_form.html',
        )

        errors = response.context['form'].errors

        self.assertIn('title', errors)
        self.assertIn('text', errors)
        self.assertIn('image', errors)
        self.assertEqual(Post.objects.count(), 0)
        
    def test_web_upload_creates_published_post(self):
        user = get_user_model().objects.create_user(
            username='webuploader',
            password='test-password',
        )
        self.client.force_login(user)

        buffer = BytesIO()
        Image.new('RGB', (10, 10), color='blue').save(
            buffer,
            format='PNG',
        )

        image = SimpleUploadedFile(
            'web-test.png',
            buffer.getvalue(),
            content_type='image/png',
        )

        with tempfile.TemporaryDirectory() as media_dir:
            with override_settings(MEDIA_ROOT=media_dir):
                response = self.client.post(
                    '/post/new/',
                    {
                        'title': 'Web upload test',
                        'text': 'Uploaded through the website',
                        'image': image,
                    },
                    format='multipart',
                )

                self.assertEqual(Post.objects.count(), 1)

                post = Post.objects.get()

                self.assertEqual(post.author, user)
                self.assertEqual(post.title, 'Web upload test')
                self.assertEqual(
                    post.text,
                    'Uploaded through the website',
                )
                self.assertIsNotNone(post.published_date)
                self.assertTrue(
                    post.image.storage.exists(post.image.name)
                )
                self.assertRedirects(
                    response,
                    f'/post/{post.pk}/',
                )
    def test_anonymous_user_can_read_post_detail(self):
        author = get_user_model().objects.create_user(
            username='publicauthor',
            password='test-password',
        )

        post = Post.objects.create(
            author=author,
            title='Public photo',
            text='Anyone can view this',
            image='blog_image/test.jpg',
            published_date=timezone.now(),
        )

        response = self.client.get(
            f'/api_root/Post/{post.pk}/'
        )

        self.assertEqual(
            response.status_code,
            status.HTTP_200_OK,
        )
        self.assertEqual(response.data['id'], post.pk)
        self.assertEqual(
            response.data['title'],
            'Public photo',
        )
        
    def test_current_user_returns_token_owner(self):
        user = get_user_model().objects.create_user(
            username='tokenowner',
            password='test-password',
        )
        token, _ = Token.objects.get_or_create(user=user)

        self.client.credentials(
            HTTP_AUTHORIZATION=f'Token {token.key}'
        )

        response = self.client.get('/api_root/me/')

        self.assertEqual(
            response.status_code,
            status.HTTP_200_OK,
        )
        self.assertEqual(response.data['id'], user.pk)
        self.assertEqual(
            response.data['username'],
            'tokenowner',
        )

    def test_current_user_rejects_anonymous_request(self):
        response = self.client.get('/api_root/me/')

        self.assertEqual(
            response.status_code,
            status.HTTP_401_UNAUTHORIZED,
        )
        
    def test_author_can_edit_own_post(self):
        author = get_user_model().objects.create_user(
            username='edit_author',
            password='test-password',
        )

        post = Post.objects.create(
            author=author,
            title='Original title',
            text='Original description',
            image='blog_image/original.jpg',
            published_date=timezone.now(),
        )

        original_image = post.image.name
        original_published_date = post.published_date

        self.client.force_login(author)

        form_response = self.client.get(
            f'/post/{post.pk}/edit/'
        )

        self.assertEqual(form_response.status_code, 200)
        self.assertTemplateUsed(
            form_response,
            'blog/post_form.html',
        )

        response = self.client.post(
            f'/post/{post.pk}/edit/',
            {
                'title': 'Updated title',
                'text': 'Updated description',
            },
        )

        post.refresh_from_db()

        self.assertRedirects(
            response,
            f'/post/{post.pk}/',
        )
        self.assertEqual(post.title, 'Updated title')
        self.assertEqual(post.text, 'Updated description')
        self.assertEqual(post.author, author)
        self.assertEqual(post.image.name, original_image)
        self.assertEqual(
            post.published_date,
            original_published_date,
        )
        self.assertEqual(Post.objects.count(), 1)
        
    def test_other_user_cannot_edit_post(self):
        author = get_user_model().objects.create_user(
            username='edit_owner',
            password='test-password',
        )
        other_user = get_user_model().objects.create_user(
            username='edit_other',
            password='test-password',
        )

        post = Post.objects.create(
            author=author,
            title='Protected title',
            text='Protected description',
            image='blog_image/test.jpg',
            published_date=timezone.now(),
        )

        self.client.force_login(other_user)

        url = f'/post/{post.pk}/edit/'

        form_response = self.client.get(url)
        self.assertEqual(form_response.status_code, 403)

        response = self.client.post(
            url,
            {
                'title': 'Unauthorized change',
                'text': 'Should not be saved',
            },
        )

        self.assertEqual(response.status_code, 403)

        post.refresh_from_db()

        self.assertEqual(post.title, 'Protected title')
        self.assertEqual(post.text, 'Protected description')
        self.assertEqual(post.author, author)


class SharedFrameHistoryTests(APITestCase):
    def setUp(self):
        self.media = tempfile.TemporaryDirectory()
        self.addCleanup(self.media.cleanup)
        override = override_settings(MEDIA_ROOT=self.media.name)
        override.enable()
        self.addCleanup(override.disable)
        self.user = get_user_model().objects.create_user(username='history-owner')
        self.other = get_user_model().objects.create_user(username='other-owner')
        self.client.force_authenticate(self.user)

    def upload(self, classes=('bottle', 'vase'), source='cctv', minute=0, objects=None):
        import json
        image = BytesIO()
        Image.new('RGB', (100, 100), 'blue').save(image, format='JPEG')
        if objects is None:
            objects = [{'object_class': name, 'last_seen_at': f'2026-12-02T12:{minute:02d}:00Z',
                        'boxes': [[.1, .2, .3, .6]]} for name in classes]
        with self.captureOnCommitCallbacks(execute=True):
            return self.client.post('/api_root/Post/', {
                'title': '5959 · ' + source + ' · ' + ', '.join(classes),
                'text': 'Shared whole frame', 'source_type': source, 'camera_name': 'CCTV',
                'objects_json': json.dumps(objects),
                'image': SimpleUploadedFile('frame.jpg', image.getvalue(), 'image/jpeg'),
            }, format='multipart')

    def test_two_classes_share_one_image_and_metadata(self):
        from pathlib import Path
        response = self.upload()
        self.assertEqual(response.status_code, 201, response.data)
        self.assertEqual(Post.objects.count(), 1)
        self.assertEqual(PostObject.objects.count(), 2)
        self.assertEqual(len(list(Path(self.media.name).rglob('*.jpg'))), 1)
        self.assertEqual({row['object_class'] for row in response.data['objects']}, {'bottle', 'vase'})
        self.assertEqual(response.data['objects'][0]['boxes'], [[.1, .2, .3, .6]])
        for name in ['bottle', 'vase']:
            history = self.client.get('/api_root/Post/', {'object_class': name, 'source_type': 'cctv'})
            self.assertEqual(len(history.data), 1)
            self.assertEqual(history.data[0]['image'], response.data['image'])

    def test_shared_frame_survives_until_last_class_releases_it(self):
        from pathlib import Path
        first = self.upload().data['id']
        image = Path(Post.objects.get(pk=first).image.path)
        for minute in range(1, 11):
            self.assertEqual(self.upload(classes=('bottle',), minute=minute).status_code, 201)
        self.assertEqual(PostObject.objects.filter(object_class='bottle').count(), 10)
        self.assertFalse(PostObject.objects.filter(post_id=first, object_class='bottle').exists())
        self.assertTrue(PostObject.objects.filter(post_id=first, object_class='vase').exists())
        self.assertTrue(image.exists())
        for minute in range(11, 21):
            self.assertEqual(self.upload(classes=('vase',), minute=minute).status_code, 201)
        self.assertFalse(Post.objects.filter(pk=first).exists())
        self.assertFalse(image.exists())
        self.assertEqual(PostObject.objects.filter(object_class='vase').count(), 10)

    def test_sources_and_accounts_are_independent(self):
        for source in ['cctv', 'phone']:
            for minute in [1, 11, 2, 10, 3, 9, 4, 8, 5, 7, 6]:
                self.assertEqual(self.upload(classes=('bottle',), source=source, minute=minute).status_code, 201)
            response = self.client.get('/api_root/Post/', {'source_type': source, 'object_class': 'bottle'})
            self.assertEqual(len(response.data), 10)
            self.assertEqual([row['objects'][0]['last_seen_at'] for row in response.data], [
                f'2026-12-02T12:{minute:02d}:00Z' for minute in range(11, 1, -1)
            ])
        self.client.force_authenticate(self.other)
        self.assertEqual(self.client.get('/api_root/Post/').data, [])
        foreign_id = self.upload().data['id']
        self.client.force_authenticate(self.user)
        self.assertEqual(self.client.get(f'/api_root/Post/{foreign_id}/').status_code, 404)
        self.assertEqual(self.client.delete(f'/api_root/Post/{foreign_id}/').status_code, 404)

    def test_seen_updates_only_the_visible_class_without_new_image(self):
        post_id = self.upload().data['id']
        url = f'/api_root/Post/{post_id}/seen/'
        response = self.client.patch(url, {'last_seen_at': '2026-12-02T12:05:00Z',
                                          'object_classes': ['bottle']}, format='json')
        self.assertEqual(response.status_code, 200)
        sightings = {row['object_class']: row for row in response.data['objects']}
        self.assertEqual(sightings['bottle']['last_seen_at'], '2026-12-02T12:05:00Z')
        self.assertEqual(sightings['vase']['last_seen_at'], '2026-12-02T12:00:00Z')
        self.assertEqual(Post.objects.count(), 1)
        self.assertEqual(self.client.patch(url, {}, format='json').status_code, 400)
        self.assertEqual(self.client.patch(url, {'last_seen_at': None, 'object_classes': ['bottle']}, format='json').status_code, 400)

    def test_invalid_coordinates_and_metadata_are_rejected(self):
        for boxes in [[[.8, .2, .1, .7]], [[0, 0, 2, 1]], [], [[0, .2, float('nan'), .6]]]:
            response = self.upload(objects=[{'object_class': 'bottle',
                'last_seen_at': '2026-12-02T12:00:00Z', 'boxes': boxes}])
            self.assertEqual(response.status_code, 400)
        self.assertEqual(self.upload(objects=[]).status_code, 400)
        self.assertEqual(self.upload(classes=('bottle', 'bottle')).status_code, 400)
        self.assertEqual(self.upload(source='invalid').status_code, 400)
        self.assertEqual(Post.objects.count(), 0)
        self.client.force_authenticate(None)
        self.assertEqual(self.upload().status_code, 401)

    def test_blog_detail_has_saved_boxes_and_selected_class(self):
        post_id = self.upload().data['id']
        self.client.force_login(self.user)
        response = self.client.get(f'/post/{post_id}/?object_class=vase')
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.context['selected_class'], 'vase')
        self.assertEqual(len(response.context['objects']), 2)
        self.assertContains(response, 'object-overlay')
        self.assertContains(response, 'object-data')
        response = self.client.get('/?object_class=vase&source_type=cctv')
        self.assertContains(response, '5959')
        self.client.logout()
        self.assertEqual(self.client.get(f'/post/{post_id}/').status_code, 404)

    def test_explicit_delete_removes_shared_image(self):
        from pathlib import Path
        post_id = self.upload().data['id']
        image = Path(Post.objects.get(pk=post_id).image.path)
        with self.captureOnCommitCallbacks(execute=True):
            self.assertEqual(self.client.delete(f'/api_root/Post/{post_id}/').status_code, 204)
        self.assertFalse(image.exists())
        self.assertEqual(PostObject.objects.count(), 0)

    def test_snapshot_image_and_metadata_cannot_be_replaced(self):
        post_id = self.upload().data['id']
        original = Post.objects.get(pk=post_id).image.name
        image = BytesIO()
        Image.new('RGB', (10, 10), 'red').save(image, format='JPEG')
        response = self.client.patch(f'/api_root/Post/{post_id}/', {
            'image': SimpleUploadedFile('replacement.jpg', image.getvalue(), 'image/jpeg'),
        }, format='multipart')
        self.assertEqual(response.status_code, 400)
        self.assertEqual(Post.objects.get(pk=post_id).image.name, original)
        self.assertEqual(self.client.patch(f'/api_root/Post/{post_id}/', {
            'objects_json': '[]',
        }, format='json').status_code, 400)
        self.client.force_login(self.user)
        self.assertEqual(self.client.get(f'/post/{post_id}/edit/').status_code, 403)

    def test_class_search_orders_by_that_class_not_other_objects(self):
        first = self.upload().data['id']
        second = self.upload(minute=1).data['id']
        # Seeing a vase more recently must not make an older bottle sighting rank first.
        response = self.client.patch(f'/api_root/Post/{first}/seen/', {
            'last_seen_at': '2026-12-02T12:05:00Z', 'object_classes': ['vase'],
        }, format='json')
        self.assertEqual(response.status_code, 200)
        response = self.client.get('/api_root/Post/?object_class=bottle')
        self.assertEqual([row['id'] for row in response.data], [second, first])
        response = self.client.get('/api_root/Post/?object_class=vase')
        self.assertEqual([row['id'] for row in response.data], [first, second])
        self.assertEqual(self.client.patch(f'/api_root/Post/{first}/seen/', {
            'last_seen_at': '2026-12-02T12:02:00Z', 'object_classes': ['vase'],
        }, format='json').status_code, 200)
        self.assertEqual(PostObject.objects.get(post_id=first, object_class='vase').last_seen_at.minute, 5)


class DemoViewerTests(APITestCase):
    def setUp(self):
        from django.contrib.auth.models import Group
        from .permissions import DEMO_VIEWER_PREFIX
        User = get_user_model()
        self.owner = User.objects.create_user(username='demo_owner')
        self.other = User.objects.create_user(username='unrelated_owner')
        self.viewer = User.objects.create_user(username='prof_viewer', password='viewer-test-password')
        self.viewer.groups.add(Group.objects.create(name=f'{DEMO_VIEWER_PREFIX}{self.owner.pk}'))
        self.post = Post.objects.create(
            author=self.owner, title='5959 demo bottle', source_type='cctv',
            published_date=timezone.now(), image='blog_image/demo.jpg',
        )
        PostObject.objects.create(
            post=self.post, object_class='bottle', last_seen_at=timezone.now(), boxes=[[.1, .1, .2, .3]],
        )
        self.hidden = [
            Post.objects.create(author=self.other, title='Other owner', source_type='cctv', published_date=timezone.now()),
            Post.objects.create(author=self.owner, title='Unpublished demo', source_type='cctv'),
            Post.objects.create(author=self.owner, title='Legacy private post', published_date=timezone.now()),
        ]

    def test_viewer_can_read_only_published_camera_records_of_assigned_owner(self):
        self.client.force_authenticate(user=self.viewer)
        for url in ['/api_root/Post/', '/api_root/Post/?object_class=bottle&source_type=cctv']:
            response = self.client.get(url)
            self.assertEqual(response.status_code, 200)
            self.assertEqual([row['id'] for row in response.json()], [self.post.pk])
        self.assertEqual(self.client.get(f'/api_root/Post/{self.post.pk}/').status_code, 200)
        for hidden in self.hidden:
            self.assertEqual(self.client.get(f'/api_root/Post/{hidden.pk}/').status_code, 404)

    def test_viewer_cannot_write_through_any_post_api_including_seen(self):
        self.client.force_authenticate(user=self.viewer)
        detail = f'/api_root/Post/{self.post.pk}/'
        for method, url, data in [
            ('post', '/api_root/Post/', {}), ('put', detail, {'title': 'changed'}),
            ('patch', detail, {'title': 'changed'}), ('delete', detail, {}),
            ('patch', detail + 'seen/', {'last_seen_at': timezone.now().isoformat(), 'object_classes': ['bottle']}),
        ]:
            with self.subTest(method=method, url=url):
                self.assertEqual(getattr(self.client, method)(url, data, format='json').status_code, 403)
        self.post.refresh_from_db()
        self.assertEqual(self.post.title, '5959 demo bottle')

    def test_web_viewer_can_browse_but_cannot_open_or_submit_write_forms(self):
        self.client.force_login(self.viewer)
        response = self.client.get('/')
        self.assertContains(response, '5959 demo bottle')
        self.assertContains(response, '읽기 전용')
        for hidden in self.hidden:
            self.assertNotContains(response, hidden.title)
            self.assertEqual(self.client.get(f'/post/{hidden.pk}/').status_code, 404)
        self.assertEqual(self.client.get(f'/post/{self.post.pk}/').status_code, 200)
        for method in ['get', 'post']:
            for url in ['/post/new/', f'/post/{self.post.pk}/edit/']:
                self.assertEqual(getattr(self.client, method)(url).status_code, 403)
        self.assertEqual(self.client.get('/admin/').status_code, 302)
        self.assertFalse(self.viewer.is_staff)
        self.assertFalse(self.viewer.is_superuser)

    def test_regular_owner_does_not_gain_access_to_other_records(self):
        self.client.force_authenticate(user=self.other)
        self.assertEqual(self.client.get(f'/api_root/Post/{self.post.pk}/').status_code, 404)
        self.client.force_authenticate(user=self.owner)
        self.assertEqual(self.client.delete(f'/api_root/Post/{self.post.pk}/').status_code, 204)

    def test_setup_command_creates_viewer_without_changing_existing_accounts(self):
        from django.core.management import call_command, CommandError
        from unittest.mock import patch
        from io import StringIO
        password = 'test-only-grading-P4ssword!'
        output = StringIO()
        with patch('blog.management.commands.create_demo_viewer.getpass', side_effect=[password, password]):
            call_command('create_demo_viewer', self.owner.username, 'new_grading_viewer', stdout=output)
        user = get_user_model().objects.get(username='new_grading_viewer')
        self.assertTrue(user.check_password(password))
        self.assertFalse(user.is_staff or user.is_superuser)
        self.assertNotIn(password, output.getvalue())
        from .permissions import demo_owner_id
        self.assertEqual(demo_owner_id(user), self.owner.pk)
        with self.assertRaises(CommandError):
            call_command('create_demo_viewer', self.owner.username, self.owner.username, stdout=output)
