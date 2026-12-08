"""Create a non-admin read-only account for one demo owner's camera records."""
from getpass import getpass

from django.contrib.auth import get_user_model
from django.contrib.auth.models import Group
from django.contrib.auth.password_validation import validate_password
from django.core.exceptions import ValidationError
from django.core.management.base import BaseCommand, CommandError
from django.db import transaction

from blog.permissions import DEMO_VIEWER_PREFIX


class Command(BaseCommand):
    help = 'Create a read-only viewer of one owner\'s published CCTV/Phone demo records.'

    def add_arguments(self, parser):
        parser.add_argument('owner', nargs='?', help='Existing dedicated demo owner username')
        parser.add_argument('viewer', nargs='?', default='prof5959', help='New public grading username')

    def handle(self, *args, **options):
        User = get_user_model()
        owner_name = options['owner'] or input('Existing demo owner username: ').strip()
        try:
            owner = User.objects.get(username=owner_name, is_active=True)
        except User.DoesNotExist:
            raise CommandError('Demo owner does not exist or is inactive.')
        if User.objects.filter(username=options['viewer']).exists():
            raise CommandError('Viewer username already exists; no existing account was changed.')
        password = getpass('New viewer password: ')
        if password != getpass('Confirm viewer password: '):
            raise CommandError('Passwords do not match.')
        user = User(username=options['viewer'])
        try:
            validate_password(password, user=user)
        except ValidationError as error:
            raise CommandError('; '.join(error.messages))
        with transaction.atomic():
            user.set_password(password)
            user.save()
            group, _ = Group.objects.get_or_create(name=f'{DEMO_VIEWER_PREFIX}{owner.pk}')
            user.groups.add(group)
        self.stdout.write(self.style.SUCCESS(
            'Created non-admin read-only viewer. Password and API token are not printed.'
        ))
