import { Link } from 'react-router';
import { buttonVariants } from '@/components/ui/button-variants';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';

interface MissingResourceProps {
  title: string;
  description?: string;
  backTo: string;
  backLabel: string;
}

/** 资源不存在/无权访问（403/404 统一卡片；不泄露资源是否存在、不显示内部细节）。 */
export function MissingResource({ title, description, backTo, backLabel }: MissingResourceProps) {
  return (
    <div className="flex justify-center py-8">
      <Card className="w-full max-w-md">
        <CardHeader>
          <CardTitle>
            <h1 className="text-xl font-semibold">{title}</h1>
          </CardTitle>
          {description ? <CardDescription>{description}</CardDescription> : null}
        </CardHeader>
        <CardContent>
          <Link to={backTo} className={buttonVariants({ variant: 'outline' })}>
            {backLabel}
          </Link>
        </CardContent>
      </Card>
    </div>
  );
}
